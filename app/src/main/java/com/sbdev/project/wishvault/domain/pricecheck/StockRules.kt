package com.sbdev.project.wishvault.domain.pricecheck

import com.sbdev.project.wishvault.domain.model.StockStatus

/** What one price check saw of a product's stock. */
enum class StockSeen {
    /** The page shows a price (and doesn't say the product is out of stock). */
    AVAILABLE,

    /** The page says the product can't be bought now. */
    OUT_OF_STOCK,

    /** The page loaded but says neither (no price, no stock line). */
    UNKNOWN,

    /** The link is dead: 404/410, or a redirect to the shop's home or search page. */
    GONE,
}

/**
 * How checks change an item's stock status. A dead link is only believed after two dead reads at
 * least [GONE_CONFIRM_MS] apart (a shop's hiccup or a page moved for an hour shouldn't stop the
 * checks); any page that loads clears the doubt.
 */
object StockRules {
    const val GONE_CONFIRM_MS = 20 * 60 * 60 * 1000L

    /** The new (status, goneSince) after [seen] at [at]. */
    fun next(status: StockStatus?, goneSince: Long?, seen: StockSeen, at: Long): Pair<StockStatus?, Long?> = when (seen) {
        // "In stock" is the normal case: an unknown status stays unknown (as on the server).
        StockSeen.AVAILABLE -> (if (status == null) null else StockStatus.IN_STOCK) to null
        StockSeen.OUT_OF_STOCK -> StockStatus.OUT_OF_STOCK to null
        StockSeen.UNKNOWN -> status.takeUnless { it == StockStatus.GONE } to null
        StockSeen.GONE -> when {
            status == StockStatus.GONE -> status to goneSince
            goneSince == null -> status to at
            at - goneSince >= GONE_CONFIRM_MS -> StockStatus.GONE to goneSince
            else -> status to goneSince
        }
    }

    /** The product is back: it was out of stock and a check found it available. */
    fun isBackInStock(before: StockStatus?, seen: StockSeen): Boolean =
        before == StockStatus.OUT_OF_STOCK && seen == StockSeen.AVAILABLE
}
