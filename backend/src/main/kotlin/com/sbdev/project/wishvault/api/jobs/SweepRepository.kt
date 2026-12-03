package com.sbdev.project.wishvault.api.jobs

import com.sbdev.project.wishvault.api.db.ItemStatus
import com.sbdev.project.wishvault.api.db.Users
import com.sbdev.project.wishvault.api.db.WishlistItems
import com.sbdev.project.wishvault.api.db.query
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.update
import java.math.BigDecimal
import java.time.OffsetDateTime
import kotlin.time.Duration
import kotlin.time.toJavaDuration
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
    /** `last_checked_at` before this claim stamped it; restored by [SweepRepository.release]. */
    val previousCheck: OffsetDateTime? = null,
    /** Failed checks in a row before this one. */
    val checkFailures: Int = 0,
    /** Whether devices are currently asked to check this item themselves. */
    val checkBlocked: Boolean = false,
)

class SweepRepository(private val db: Database) {

    /**
     * Claims up to [limit] items due for a check (never checked, or last checked before
     * [dueBefore], and not held back by `next_check_at`), oldest check first, and stamps them
     * `last_checked_at = claimedAt`.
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
                WishlistItems.lastCheckedAt, WishlistItems.checkFailures, WishlistItems.checkBlocked,
            )
            .where {
                (WishlistItems.status eq ItemStatus.ACTIVE.name) and
                    (WishlistItems.isPurchased eq false) and
                    WishlistItems.deletedAt.isNull() and
                    WishlistItems.url.isNotNull() and
                    (WishlistItems.lastCheckedAt.isNull() or (WishlistItems.lastCheckedAt less dueBefore)) and
                    (WishlistItems.nextCheckAt.isNull() or (WishlistItems.nextCheckAt lessEq claimedAt))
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
                    previousCheck = row[WishlistItems.lastCheckedAt],
                    checkFailures = row[WishlistItems.checkFailures],
                    checkBlocked = row[WishlistItems.checkBlocked],
                )
            }
        if (items.isNotEmpty()) {
            WishlistItems.update({ WishlistItems.id inList items.map { it.id } }) {
                it[lastCheckedAt] = claimedAt
            }
        }
        items
    }

    /**
     * Records how checking [items] went. A readable page ([FetchResult.Found], [FetchResult.NoPrice])
     * clears the failure count. A failure counts one more in a row and holds the item back for
     * [recheckAfter] × 2^(failures − 1), at most [maxHoldBack]: the first failure waits the usual
     * interval, a link that keeps failing is tried less and less often.
     *
     * `check_blocked` turns on after [BLOCKED_AFTER] failures in a row ending with a bot check, and
     * off with a readable page; other failures (dead links, network errors) leave it as it is,
     * since a device can't do better there. It is a synced field, so items whose flag flips take
     * the per-user lock first, like every synced write (see SyncRepository).
     */
    suspend fun recordCheck(
        items: List<ClaimedItem>,
        result: FetchResult,
        checkedAt: OffsetDateTime,
        recheckAfter: Duration,
        maxHoldBack: Duration,
    ) = db.query {
        val readable = result is FetchResult.Found || result == FetchResult.NoPrice
        fun failuresOf(item: ClaimedItem) = if (readable) 0 else item.checkFailures + 1
        fun blockedOf(item: ClaimedItem) = when {
            readable -> false
            result is FetchResult.Blocked && failuresOf(item) >= BLOCKED_AFTER -> true
            else -> item.checkBlocked
        }
        items.filter { blockedOf(it) != it.checkBlocked }.map { it.userId }.distinct().sorted().forEach { uid ->
            Users.select(Users.id).where { Users.id eq uid }.forUpdate(ForUpdateOption.ForUpdate).singleOrNull()
        }
        items.forEach { item ->
            val failures = failuresOf(item)
            WishlistItems.update({ WishlistItems.id eq item.id }) {
                it[lastCheckedAt] = checkedAt
                it[checkFailures] = failures
                it[nextCheckAt] = if (failures == 0) null else checkedAt.plus(holdBack(failures, recheckAfter, maxHoldBack).toJavaDuration())
                it[checkBlocked] = blockedOf(item)
            }
        }
    }

    /**
     * Hands back items that were claimed but not checked (their store was backing off): their
     * previous `last_checked_at` returns, so they stay first in line for the next sweep.
     */
    suspend fun release(items: List<ClaimedItem>) = db.query {
        items.forEach { item ->
            WishlistItems.update({ WishlistItems.id eq item.id }) { it[lastCheckedAt] = item.previousCheck }
        }
    }

    companion object {
        /** Bot checks in a row before devices are asked to check an item themselves. */
        const val BLOCKED_AFTER = 2

        fun holdBack(failures: Int, recheckAfter: Duration, max: Duration): Duration =
            (recheckAfter * (1L shl (failures - 1).coerceIn(0, 20)).toDouble()).coerceAtMost(max)
    }
}
