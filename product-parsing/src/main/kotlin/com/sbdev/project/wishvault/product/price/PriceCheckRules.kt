package com.sbdev.project.wishvault.product.price

/** What a price check means for an item. */
enum class PriceChange { DROPPED, INCREASED, UNCHANGED, NOT_FOUND }

/** A price read from a product page; [currency] is an ISO 4217 code when known. */
data class PagePrice(val amount: Double, val currency: String?)

/** How the app and the server compare prices, so both reach the same verdict. */
object PriceCheckRules {
    /** Prices are compared to the cent; tiny float noise isn't a change. */
    fun evaluate(current: Double, observed: Double?): PriceChange = when {
        observed == null -> PriceChange.NOT_FOUND
        observed < current - EPSILON -> PriceChange.DROPPED
        observed > current + EPSILON -> PriceChange.INCREASED
        else -> PriceChange.UNCHANGED
    }

    /** A page price only counts if it's in the item's currency (or the page doesn't say). */
    fun accepts(page: PagePrice, itemCurrency: String): Boolean =
        page.currency == null || page.currency.equals(itemCurrency, ignoreCase = true)

    /**
     * A page price far below the current one is more likely a misread (an EMI amount, an
     * accessory's price, a store that changed its pages) than a 90% sale: it isn't applied.
     * Without a current price ([current] null or 0) anything goes.
     */
    fun isPlausible(current: Double?, observed: Double): Boolean =
        current == null || current <= 0.0 || observed >= current * MIN_PLAUSIBLE_RATIO

    /** Prices below this fraction of the current one are treated as misreads. */
    const val MIN_PLAUSIBLE_RATIO = 0.10

    private const val EPSILON = 0.005
}
