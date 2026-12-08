package com.sbdev.project.wishvault.api.jobs

import com.sbdev.project.wishvault.api.db.ItemStatus
import com.sbdev.project.wishvault.api.db.PriceHistory
import com.sbdev.project.wishvault.api.db.Users
import com.sbdev.project.wishvault.api.db.WishlistItems
import com.sbdev.project.wishvault.api.db.query
import com.sbdev.project.wishvault.product.price.PagePrice
import com.sbdev.project.wishvault.product.price.PriceChange
import com.sbdev.project.wishvault.product.price.PriceCheckRules
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime
import kotlin.uuid.Uuid

/** An item whose price went down: what the push says. */
data class PriceDrop(
    val userId: String,
    val itemId: Uuid,
    val oldPrice: BigDecimal,
    val newPrice: BigDecimal,
    val currency: String?,
    val checkedAt: OffsetDateTime,
)

/**
 * Applies a price found on a product page (by the sweep, or by a phone) to an item, comparing with the same rules as the app
 * (product-parsing's [PriceCheckRules]).
 *
 * A change updates `current_price` / `previous_price`, appends `price_history`, and counts as a
 * synced change (new `change_seq`, `price_updated_at` moved to the check time), so devices pick up
 * the new price. `updated_at` is left alone: it is the user's fields' edit time, so an offline
 * edit made before the check still wins those fields. Takes the per-user lock first, like every synced write (see SyncRepository).
 */
class PriceRecorder(private val db: Database) {

    /** Returns the drop to announce, or null when there's nothing to tell the user. */
    suspend fun apply(item: ClaimedItem, found: FetchResult.Found, checkedAt: OffsetDateTime): PriceDrop? =
        apply(item.id, item.userId, found, checkedAt)

    /** As above, for item [itemId] of user [userId] (e.g. a price a phone read for the product). */
    suspend fun apply(itemId: Uuid, userId: String, found: FetchResult.Found, checkedAt: OffsetDateTime): PriceDrop? = db.query {
        Users.select(Users.id).where { Users.id eq userId }.forUpdate(ForUpdateOption.ForUpdate).singleOrNull()
            ?: return@query null // account deleted meanwhile
        // Read again under the lock: the user may have edited, bought or deleted it since.
        val row = WishlistItems.selectAll().where { WishlistItems.id eq itemId }
            .forUpdate(ForUpdateOption.ForUpdate).singleOrNull() ?: return@query null
        if (row[WishlistItems.deletedAt] != null || row[WishlistItems.isPurchased] ||
            row[WishlistItems.status] != ItemStatus.ACTIVE.name
        ) return@query null

        val itemCurrency = row[WishlistItems.currency]
        if (itemCurrency != null && !PriceCheckRules.accepts(PagePrice(found.price, found.currency), itemCurrency)) {
            log.info("Item {}: page price is in {}, the item in {}; ignored", itemId, found.currency, itemCurrency)
            return@query null
        }
        val observed = money(found.price)
        val current = row[WishlistItems.currentPrice]
        val priceUpdatedAt = maxOf(row[WishlistItems.priceUpdatedAt], checkedAt)

        if (current == null) {
            // A wish saved without a price: the page gives it one. Nothing dropped.
            WishlistItems.update({ WishlistItems.id eq itemId }) {
                it[currentPrice] = observed
                it[initialPrice] = row[WishlistItems.initialPrice] ?: observed
                it[WishlistItems.priceUpdatedAt] = priceUpdatedAt
            }
            history(itemId, observed, checkedAt)
            return@query null
        }
        if (!PriceCheckRules.isPlausible(current.toDouble(), observed.toDouble())) {
            // More likely a misread (an EMI amount, an accessory's price) than a 90% sale.
            log.warn("Item {}: page price {} is implausibly far below {}; ignored", itemId, observed, current)
            return@query null
        }

        when (PriceCheckRules.evaluate(current.toDouble(), observed.toDouble())) {
            PriceChange.UNCHANGED, PriceChange.NOT_FOUND -> null
            PriceChange.DROPPED, PriceChange.INCREASED -> {
                WishlistItems.update({ WishlistItems.id eq itemId }) {
                    it[currentPrice] = observed
                    it[previousPrice] = current
                    it[WishlistItems.priceUpdatedAt] = priceUpdatedAt
                }
                history(itemId, observed, checkedAt)
                if (observed < current) {
                    PriceDrop(userId, itemId, current, observed, itemCurrency ?: found.currency, checkedAt)
                } else {
                    null
                }
            }
        }
    }

    private fun history(itemId: Uuid, price: BigDecimal, at: OffsetDateTime) {
        PriceHistory.insert {
            it[PriceHistory.itemId] = itemId
            it[PriceHistory.price] = price
            it[recordedAt] = at
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(PriceRecorder::class.java)

        fun money(price: Double): BigDecimal = BigDecimal.valueOf(price).setScale(2, RoundingMode.HALF_UP)
    }
}
