package com.sbdev.project.wishvault.api.jobs

import com.sbdev.project.wishvault.api.db.ItemStatus
import com.sbdev.project.wishvault.api.db.WishlistItems
import com.sbdev.project.wishvault.api.db.query
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.update
import java.math.BigDecimal
import java.time.OffsetDateTime
import kotlin.uuid.Uuid

/** An item the sweep has claimed and will check. */
data class ClaimedItem(
    val id: Uuid,
    val userId: String,
    /** Page to load: the cleaned link, or the link as saved when it couldn't be cleaned. */
    val fetchUrl: String,
    /** Items with the same key are the same product: it's fetched once per sweep for all of them. */
    val productKey: String,
    val currency: String?,
    val currentPrice: BigDecimal?,
    val targetPrice: BigDecimal?,
)

class SweepRepository(private val db: Database) {

    /**
     * Claims up to [limit] items due for a check (never checked, or last checked before
     * [dueBefore]), oldest check first, and stamps them `last_checked_at = claimedAt`.
     *
     * Rows are locked with `FOR UPDATE SKIP LOCKED` only for this short transaction, so a
     * concurrent sweep skips them instead of waiting; once committed the stamp keeps them out of
     * any claim with an earlier [dueBefore]. No connection is held while pages load.
     *
     * The stamp is bookkeeping only: it doesn't advance the item's `change_seq` (migration V3),
     * so it isn't synced and doesn't need the per-user lock that synced writes take.
     */
    suspend fun claim(dueBefore: OffsetDateTime, claimedAt: OffsetDateTime, limit: Int): List<ClaimedItem> = db.query {
        val items = WishlistItems
            .select(
                WishlistItems.id, WishlistItems.userId, WishlistItems.url, WishlistItems.normalizedUrl,
                WishlistItems.productHash, WishlistItems.currency, WishlistItems.currentPrice, WishlistItems.targetPrice,
            )
            .where {
                (WishlistItems.status eq ItemStatus.ACTIVE.name) and
                    (WishlistItems.isPurchased eq false) and
                    WishlistItems.deletedAt.isNull() and
                    WishlistItems.url.isNotNull() and
                    (WishlistItems.lastCheckedAt.isNull() or (WishlistItems.lastCheckedAt less dueBefore))
            }
            .orderBy(WishlistItems.lastCheckedAt to SortOrder.ASC_NULLS_FIRST)
            .limit(limit)
            .forUpdate(ForUpdateOption.PostgreSQL.ForUpdate(ForUpdateOption.PostgreSQL.MODE.SKIP_LOCKED))
            .mapNotNull { row ->
                val link = row[WishlistItems.url]?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val normalized = row[WishlistItems.normalizedUrl]?.takeIf { it.isNotBlank() }
                ClaimedItem(
                    id = row[WishlistItems.id],
                    userId = row[WishlistItems.userId],
                    fetchUrl = normalized ?: link,
                    productKey = row[WishlistItems.productHash]?.let { "hash:$it" } ?: "url:${normalized ?: link}",
                    currency = row[WishlistItems.currency],
                    currentPrice = row[WishlistItems.currentPrice],
                    targetPrice = row[WishlistItems.targetPrice],
                )
            }
        if (items.isNotEmpty()) {
            WishlistItems.update({ WishlistItems.id inList items.map { it.id } }) {
                it[lastCheckedAt] = claimedAt
            }
        }
        items
    }
}
