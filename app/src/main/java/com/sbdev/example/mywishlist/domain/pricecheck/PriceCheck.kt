package com.sbdev.example.mywishlist.domain.pricecheck

import com.sbdev.example.mywishlist.domain.model.WishItem
import com.sbdev.example.mywishlist.domain.repository.WishItemRepository
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException

/** What a price check means for an item. */
enum class PriceChange { DROPPED, INCREASED, UNCHANGED, NOT_FOUND }

/** A price read from a product page; [currency] is an ISO 4217 code when known. */
data class PagePrice(val amount: Double, val currency: String?)

/** Reads the current price of a product page (the Tier 1 extractor in the app). */
fun interface ProductPriceSource {
    suspend fun currentPrice(url: String): PagePrice?
}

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

    private const val EPSILON = 0.005
}

/**
 * Checks the current price of items that are due, oldest check first. Network access is behind
 * [ProductPriceSource] so this runs on the JVM in tests.
 */
class PriceCheckRunner(
    private val items: WishItemRepository,
    private val source: ProductPriceSource,
    private val now: () -> Long,
    private val pauseBetweenRequestsMs: Long = 1_500,
) {
    data class Summary(val checked: Int, val dropped: Int, val increased: Int, val notFound: Int)

    /**
     * @param appCurrency used for items without their own currency.
     * @param force check every eligible item regardless of when it was last checked.
     */
    suspend fun run(appCurrency: String, force: Boolean = false): Summary {
        val time = now()
        val due = items.itemsDueForPriceCheck(checkedBefore = if (force) time else time - MIN_INTERVAL_MS, limit = MAX_ITEMS_PER_RUN)
        var dropped = 0
        var increased = 0
        var notFound = 0
        due.forEachIndexed { index, item ->
            if (index > 0) delay(pauseBetweenRequestsMs)
            val observed = priceOf(item, appCurrency)
            when (items.recordPriceCheck(item.id, observed, time)) {
                PriceChange.DROPPED -> dropped++
                PriceChange.INCREASED -> increased++
                PriceChange.NOT_FOUND -> notFound++
                PriceChange.UNCHANGED -> Unit
            }
        }
        return Summary(due.size, dropped, increased, notFound)
    }

    private suspend fun priceOf(item: WishItem, appCurrency: String): Double? {
        val url = item.normalizedUrl ?: return null
        val page = try {
            source.currentPrice(url)
        } catch (e: CancellationException) {
            throw e // let WorkManager stop the run
        } catch (e: Exception) {
            null
        } ?: return null
        return page.amount.takeIf { PriceCheckRules.accepts(page, item.currency ?: appCurrency) }
    }

    companion object {
        const val MIN_INTERVAL_MS = 12 * 60 * 60 * 1000L
        const val MAX_ITEMS_PER_RUN = 20
    }
}
