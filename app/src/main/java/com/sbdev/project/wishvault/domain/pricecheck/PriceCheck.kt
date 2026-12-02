package com.sbdev.project.wishvault.domain.pricecheck

import com.sbdev.project.wishvault.product.price.PagePrice
import com.sbdev.project.wishvault.product.price.PriceChange
import com.sbdev.project.wishvault.product.price.PriceCheckRules
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.repository.WishItemRepository
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException

/** Reads the current price of a product page (the Tier 1 extractor in the app). */
fun interface ProductPriceSource {
    suspend fun currentPrice(url: String): PagePrice?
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
     * @param onlyServerBlocked only items the server reports it can't check (signed in: the
     *   server checks the rest and pushes drops).
     */
    suspend fun run(appCurrency: String, force: Boolean = false, onlyServerBlocked: Boolean = false): Summary {
        val time = now()
        val due = items.itemsDueForPriceCheck(
            checkedBefore = if (force) time else time - MIN_INTERVAL_MS,
            limit = MAX_ITEMS_PER_RUN,
            onlyServerBlocked = onlyServerBlocked,
        )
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
