package com.sbdev.project.wishvault.api.prices

import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.inList
import com.sbdev.project.wishvault.api.db.ItemStatus
import com.sbdev.project.wishvault.api.db.ProductPrices
import com.sbdev.project.wishvault.api.db.Users
import com.sbdev.project.wishvault.api.db.WishlistItems
import com.sbdev.project.wishvault.api.db.query
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlin.uuid.Uuid

/** Where a phone read a price. */
enum class ObservationSource {
    /** A price check (daily, or the "Check prices" button). */
    CHECK,

    /** The link preview's price, kept when the item was added. */
    PREVIEW,
}

/** What a product page showed a phone. */
enum class ObservationStatus {
    /** A price ([PriceObservation.price]). */
    FOUND,

    /** Loaded, but no price (or only a misread one). */
    NO_PRICE,

    /** The page says the product can't be bought now. */
    OUT_OF_STOCK,

    /** A dead link: 404/410, or a redirect to the shop's home or search page. */
    GONE,
}

/** Whether an item's product can be bought, as the phones' readings found. */
enum class StockStatus { IN_STOCK, OUT_OF_STOCK, GONE }

/** A price a phone read on an item's product page; [price] null: the page showed none ([status] says why). */
data class PriceObservation(
    val itemId: Uuid,
    val price: Double?,
    val currency: String?,
    val checkedAt: OffsetDateTime,
    val source: ObservationSource,
    val status: ObservationStatus = if (price == null) ObservationStatus.NO_PRICE else ObservationStatus.FOUND,
)

/** A tracked item whose stock status a reading changed. */
data class StockChange(val itemId: Uuid, val userId: String, val before: StockStatus?, val after: StockStatus)

/** What started a phone's price check. */
enum class CheckKind {
    /** The daily check. */
    AUTO,

    /** The "Check prices" button. */
    MANUAL,
}

/** The account's last price check (from any phone) and its "Check prices" slot, as stored. */
data class CheckStatus(
    val lastCheckAt: OffsetDateTime?,
    val lastCheckKind: CheckKind?,
    val lastManualCheckAt: OffsetDateTime?,
)

/** Outcome of asking for the account's "Check prices" slot. */
data class ManualCheck(val granted: Boolean, val nextAllowedAt: OffsetDateTime)

/** Database side of phone price checks (V6). */
class PriceObservationRepository(private val db: Database) {

    /**
     * Counts [count] more observations for [uid] on [day] and returns how many of them fit under
     * [cap] for that day. Under the user's row lock, so parallel uploads can't both slip through.
     */
    suspend fun takeObservationQuota(uid: String, count: Int, day: LocalDate, cap: Int): Int = db.query {
        val row = Users.select(Users.observationDay, Users.observationCount).where { Users.id eq uid }
            .forUpdate(ForUpdateOption.ForUpdate).singleOrNull() ?: return@query 0
        val before = if (row[Users.observationDay] == day) row[Users.observationCount] else 0
        Users.update({ Users.id eq uid }) {
            it[observationDay] = day
            it[observationCount] = before + count
        }
        (cap - before).coerceIn(0, count)
    }

    /**
     * The product of [itemId] if [uid] owns it and it is a live item with a product identity;
     * null otherwise (someone else's item, deleted, not synced yet, no link).
     */
    suspend fun productOf(uid: String, itemId: Uuid): String? = db.query {
        WishlistItems.select(WishlistItems.productHash)
            .where {
                (WishlistItems.id eq itemId) and (WishlistItems.userId eq uid) and
                    WishlistItems.deletedAt.isNull() and WishlistItems.productHash.isNotNull()
            }
            .singleOrNull()?.get(WishlistItems.productHash)
    }

    /**
     * Keeps [observation] as the product's latest reading unless a newer one is already there.
     * Returns when the product's run of dead-link readings started (null: the page loaded, or this
     * reading is older than the stored one).
     */
    suspend fun recordProductPrice(productHash: String, uid: String, observation: PriceObservation): OffsetDateTime? = db.query {
        val stored = ProductPrices.select(ProductPrices.observedAt, ProductPrices.goneSince)
            .where { ProductPrices.productHash eq productHash }
            .forUpdate(ForUpdateOption.ForUpdate).singleOrNull()
        if (stored != null && !stored[ProductPrices.observedAt].isBefore(observation.checkedAt)) return@query null
        val goneSince = if (observation.status == ObservationStatus.GONE) stored?.get(ProductPrices.goneSince) ?: observation.checkedAt else null
        ProductPrices.upsert(ProductPrices.productHash) {
            it[ProductPrices.productHash] = productHash
            it[price] = observation.price?.let { p -> BigDecimal.valueOf(p).setScale(2, RoundingMode.HALF_UP) }
            it[currency] = observation.currency
            it[observedAt] = observation.checkedAt
            it[observedBy] = uid
            it[observationSource] = observation.source.name
            it[status] = observation.status.name
            it[ProductPrices.goneSince] = goneSince
        }
        goneSince
    }

    /**
     * Sets [status] on every tracked item of the product whose status differs (a real change: it
     * goes to devices in the next sync). With [onlyKnown], items whose status isn't known are left
     * so: "in stock" is the normal case, not worth a sync of every item. Returns the items changed.
     */
    suspend fun setStock(productHash: String, status: StockStatus, onlyKnown: Boolean = false): List<StockChange> = db.query {
        val differs = if (onlyKnown) WishlistItems.stockStatus neq status.name
        else WishlistItems.stockStatus.isNull() or (WishlistItems.stockStatus neq status.name)
        val changed = WishlistItems.select(WishlistItems.id, WishlistItems.userId, WishlistItems.stockStatus)
            .where { (WishlistItems.productHash eq productHash) and tracked() and differs }
            .map { StockChange(it[WishlistItems.id], it[WishlistItems.userId], it[WishlistItems.stockStatus]?.let(StockStatus::valueOf), status) }
        if (changed.isNotEmpty()) {
            WishlistItems.update({ WishlistItems.id inList changed.map { it.itemId } }) { it[stockStatus] = status.name }
        }
        changed
    }

    /**
     * Notes the check on every item of the product: a page read, so it is a successful check
     * (failures cleared). Bookkeeping only (V3/V4): it doesn't put items back in the change feed.
     */
    suspend fun stampChecked(productHash: String, checkedAt: OffsetDateTime) = db.query {
        WishlistItems.update({
            (WishlistItems.productHash eq productHash) and
                (WishlistItems.lastCheckedAt.isNull() or (WishlistItems.lastCheckedAt less checkedAt))
        }) {
            it[lastCheckedAt] = checkedAt
            it[checkFailures] = 0
            it[nextCheckAt] = null
        }
    }

    /** Live, not bought items of any user tracking [productHash]: (item, owner). */
    suspend fun trackers(productHash: String): List<Pair<Uuid, String>> = db.query {
        WishlistItems.select(WishlistItems.id, WishlistItems.userId)
            .where { (WishlistItems.productHash eq productHash) and tracked() }
            .map { it[WishlistItems.id] to it[WishlistItems.userId] }
    }

    /**
     * [uid]'s tracked items with a link whose product no phone has read since [observedAfter]:
     * the ones a phone should check now.
     */
    suspend fun dueItems(uid: String, observedAfter: OffsetDateTime): List<Uuid> = db.query {
        WishlistItems.join(ProductPrices, JoinType.LEFT, WishlistItems.productHash, ProductPrices.productHash)
            .select(WishlistItems.id)
            .where {
                (WishlistItems.userId eq uid) and tracked() and WishlistItems.url.isNotNull() and
                    // A confirmed dead link isn't checked again until its link changes.
                    (WishlistItems.stockStatus.isNull() or (WishlistItems.stockStatus neq StockStatus.GONE.name)) and
                    (ProductPrices.observedAt.isNull() or (ProductPrices.observedAt less observedAfter))
            }
            .map { it[WishlistItems.id] }
    }

    /**
     * Takes the account's "Check prices" slot if the last one is at least [cooldown] old. Under
     * the user's row lock: two devices asking at once get one slot between them.
     */
    suspend fun takeManualCheck(uid: String, now: OffsetDateTime, cooldown: java.time.Duration): ManualCheck = db.query {
        val last = Users.select(Users.lastManualCheckAt).where { Users.id eq uid }
            .forUpdate(ForUpdateOption.ForUpdate).singleOrNull()?.get(Users.lastManualCheckAt)
        if (last != null && last.plus(cooldown).isAfter(now)) {
            ManualCheck(granted = false, nextAllowedAt = last.plus(cooldown))
        } else {
            Users.update({ Users.id eq uid }) { it[lastManualCheckAt] = now }
            ManualCheck(granted = true, nextAllowedAt = now.plus(cooldown))
        }
    }

    private fun tracked() =
        WishlistItems.deletedAt.isNull() and (WishlistItems.isPurchased eq false) and
            (WishlistItems.status eq ItemStatus.ACTIVE.name)

    /** Records a price check [uid]'s phone finished at [at], unless a later one is already stored. */
    suspend fun recordCheck(uid: String, at: OffsetDateTime, kind: CheckKind) = db.query {
        Users.update({ (Users.id eq uid) and (Users.lastCheckAt.isNull() or (Users.lastCheckAt less at)) }) {
            it[lastCheckAt] = at
            it[lastCheckKind] = kind.name
        }
    }

    suspend fun checkStatus(uid: String): CheckStatus = db.query {
        val row = Users.select(Users.lastCheckAt, Users.lastCheckKind, Users.lastManualCheckAt)
            .where { Users.id eq uid }.singleOrNull()
        CheckStatus(
            lastCheckAt = row?.get(Users.lastCheckAt),
            lastCheckKind = row?.get(Users.lastCheckKind)?.let { kind -> CheckKind.entries.firstOrNull { it.name == kind } },
            lastManualCheckAt = row?.get(Users.lastManualCheckAt),
        )
    }
}
