package com.sbdev.project.wishvault.domain.pricecheck

import com.sbdev.project.wishvault.product.price.PagePrice
import com.sbdev.project.wishvault.product.price.PriceChange
import com.sbdev.project.wishvault.product.price.PriceCheckRules
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.repository.WishItemRepository
import kotlinx.coroutines.delay
import java.net.URI
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

/** What loading a product page gave. */
sealed interface PageRead {
    /** The page shows [price]. */
    data class Found(val price: PagePrice) : PageRead

    /** The page loaded but shows no price, and doesn't say why. */
    data object NoPrice : PageRead

    /** The page says the product can't be bought now (any price on it is stale). */
    data object OutOfStock : PageRead

    /** The link is dead: 404/410, or the shop redirected to its home or search page. */
    data object Gone : PageRead

    /** The page couldn't be read: network error, or the shop refused (bot check). */
    data object Failed : PageRead
}

/** Reads a product page (the app's extractor). */
fun interface ProductPriceSource {
    suspend fun read(url: String): PageRead
}

/** Where a price reading came from, as the server is told. */
enum class PriceSource {
    /** A price check (daily, or "Check prices"). */
    CHECK,

    /** The link preview's price, kept when the item was added. */
    PREVIEW,
}

/** What a page read showed, as the server is told. */
enum class ObservedStatus {
    FOUND,

    /** No price (or only a misread one). */
    NO_PRICE,
    OUT_OF_STOCK,

    /** A dead link. */
    GONE,
}

/**
 * Hands what this phone read on an item's page to the server, which shares it with everyone
 * tracking the same product. [price] null: the page showed none ([status] says why).
 */
fun interface PriceReporter {
    suspend fun report(itemId: Long, price: PagePrice?, checkedAt: Long, source: PriceSource, status: ObservedStatus)
}

/**
 * Checks the current price of items that are due, oldest check first. Network access is behind
 * [ProductPriceSource] so this runs on the JVM in tests.
 *
 * Gentle with shops, since the requests come from the user's own connection: a random pause
 * between pages ([pauseMs]), at most [MAX_ITEMS_PER_RUN] pages per run and [MAX_PER_STORE] per
 * shop, and a shop whose pages fail [STORE_FAILURES] times in a row is left alone for the rest of
 * the run (its items stay due).
 *
 * [onDrop] is told of each drop found, with the item as it was before the check and the new
 * price (to notify the user); [onBackInStock] of each item found available again after being out
 * of stock; [reporter] gets every page read, to share it. Failures in these don't stop the run.
 */
class PriceCheckRunner(
    private val items: WishItemRepository,
    private val source: ProductPriceSource,
    private val now: () -> Long,
    private val pauseMs: () -> Long = { Random.nextLong(MIN_PAUSE_MS, MAX_PAUSE_MS + 1) },
    private val onDrop: suspend (item: WishItem, newPrice: Double) -> Unit = { _, _ -> },
    private val reporter: PriceReporter = PriceReporter { _, _, _, _, _ -> },
    private val onBackInStock: suspend (item: WishItem) -> Unit = {},
) {
    /**
     * [misread]: prices ignored as implausible (see [PriceCheckRules.isPlausible]).
     * [storesWithoutPrices]: shops whose pages loaded [STORE_CHANGE_PAGES]+ times this run without a
     * single price: probably changed their pages, so the parser needs a look.
     */
    data class Summary(
        val checked: Int,
        val dropped: Int,
        val increased: Int,
        val notFound: Int,
        val misread: Int = 0,
        val storesWithoutPrices: List<String> = emptyList(),
        val outOfStock: Int = 0,
        val gone: Int = 0,
    )

    /**
     * @param appCurrency used for items without their own currency.
     * @param force check every item with a link regardless of when it was last checked
     *   ("Check prices").
     * @param dueIds signed in: the items the server says are due (no phone read their product
     *   lately); null checks the items this phone hasn't checked for [MIN_INTERVAL_MS].
     */
    suspend fun run(appCurrency: String, force: Boolean = false, dueIds: Set<Long>? = null): Summary {
        val time = now()
        val checkedBefore = when {
            force -> time
            dueIds != null -> time - SERVER_DUE_GUARD_MS
            else -> time - MIN_INTERVAL_MS
        }
        val candidates = items.itemsDueForPriceCheck(checkedBefore = checkedBefore, limit = CANDIDATES)
            .filter { dueIds == null || it.id in dueIds }
        val perStore = mutableMapOf<String?, Int>()
        val due = candidates.filter { item ->
            val store = storeOf(item.normalizedUrl)
            val taken = perStore.getOrDefault(store, 0)
            (taken < MAX_PER_STORE).also { if (it) perStore[store] = taken + 1 }
        }.take(MAX_ITEMS_PER_RUN)

        var checked = 0
        var dropped = 0
        var increased = 0
        var notFound = 0
        var misread = 0
        var outOfStock = 0
        var gone = 0
        val loadedPerStore = mutableMapOf<String, Int>()
        val pricedStores = mutableSetOf<String>()
        val failuresInRow = mutableMapOf<String?, Int>()
        var requests = 0
        for (item in due) {
            val url = item.normalizedUrl
            val store = storeOf(url)
            if (store != null && failuresInRow.getOrDefault(store, 0) >= STORE_FAILURES) continue
            val read = if (url == null) PageRead.Failed else {
                if (requests++ > 0) delay(pauseMs())
                readSafely(url)
            }
            failuresInRow[store] = if (read == PageRead.Failed) failuresInRow.getOrDefault(store, 0) + 1 else 0
            val found = (read as? PageRead.Found)?.price
            // A price far below the current one is a misread, not a sale: neither applied nor shared.
            val plausible = found?.takeIf { PriceCheckRules.isPlausible(item.price, it.amount) }
            if (found != null && plausible == null) misread++
            if (store != null && read != PageRead.Failed && read != PageRead.Gone) {
                loadedPerStore[store] = loadedPerStore.getOrDefault(store, 0) + 1
                // An out-of-stock page was understood too: the parser works for this shop.
                if (plausible != null || read == PageRead.OutOfStock) pricedStores += store
            }
            val status = when (read) {
                is PageRead.Found -> if (plausible != null) ObservedStatus.FOUND else ObservedStatus.NO_PRICE
                PageRead.NoPrice -> ObservedStatus.NO_PRICE
                PageRead.OutOfStock -> ObservedStatus.OUT_OF_STOCK.also { outOfStock++ }
                PageRead.Gone -> ObservedStatus.GONE.also { gone++ }
                PageRead.Failed -> null
            }
            if (status != null) share(item, plausible, time, status)

            val observed = plausible?.takeIf { PriceCheckRules.accepts(it, item.currency ?: appCurrency) }?.amount
            checked++
            when (items.recordPriceCheck(item.id, observed, time)) {
                PriceChange.DROPPED -> {
                    dropped++
                    if (observed != null) notifyDrop(item, observed)
                }
                PriceChange.INCREASED -> increased++
                PriceChange.NOT_FOUND -> notFound++
                PriceChange.UNCHANGED -> Unit
            }
            val seen = when (read) {
                is PageRead.Found -> StockSeen.AVAILABLE
                PageRead.NoPrice -> StockSeen.UNKNOWN
                PageRead.OutOfStock -> StockSeen.OUT_OF_STOCK
                PageRead.Gone -> StockSeen.GONE
                PageRead.Failed -> null
            }
            if (seen != null) {
                quietly { items.recordStock(item.id, seen, time) }
                if (StockRules.isBackInStock(item.stockStatus, seen)) quietly { onBackInStock(item) }
            }
        }
        val storesWithoutPrices = loadedPerStore.filter { (store, pages) -> pages >= STORE_CHANGE_PAGES && store !in pricedStores }.keys
        return Summary(checked, dropped, increased, notFound, misread, storesWithoutPrices.sorted(), outOfStock, gone)
    }

    private suspend fun readSafely(url: String): PageRead = try {
        source.read(url)
    } catch (e: CancellationException) {
        throw e // let WorkManager stop the run
    } catch (_: Exception) {
        PageRead.Failed
    }

    private suspend fun notifyDrop(item: WishItem, newPrice: Double) = quietly { onDrop(item, newPrice) }

    private suspend fun share(item: WishItem, price: PagePrice?, time: Long, status: ObservedStatus) =
        quietly { reporter.report(item.id, price, time, PriceSource.CHECK, status) }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The check itself is saved either way.
        }
    }

    companion object {
        /** Without the server's due list (it couldn't be reached): checked again after this long. */
        const val MIN_INTERVAL_MS = 20 * 60 * 60 * 1000L

        /** Signed in: not again within this, whatever the server says (e.g. a report not yet uploaded). */
        const val SERVER_DUE_GUARD_MS = 12 * 60 * 60 * 1000L
        const val MAX_ITEMS_PER_RUN = 20
        const val MAX_PER_STORE = 8
        const val STORE_FAILURES = 2

        /** Pages of one shop that loaded without a price, in one run, before it's flagged as changed. */
        const val STORE_CHANGE_PAGES = 3
        const val MIN_PAUSE_MS = 4_000L
        const val MAX_PAUSE_MS = 10_000L

        /** Items looked at before the per-shop and per-run limits are applied. */
        private const val CANDIDATES = 500

        private val TWO_PART_SUFFIXES = setOf("co.in", "co.uk", "co.jp", "com.au", "com.br", "com.mx", "com.sg", "co.nz", "com.tr")

        /** The shop's registrable domain (e.g. `amazon.in`), for per-shop limits; null without a host. */
        fun storeOf(url: String?): String? {
            val host = url?.let { runCatching { URI(it).host }.getOrNull() }?.lowercase()?.removePrefix("www.") ?: return null
            val labels = host.split('.')
            val keep = if (labels.size >= 3 && labels.takeLast(2).joinToString(".") in TWO_PART_SUFFIXES) 3 else 2
            return labels.takeLast(keep).joinToString(".")
        }
    }
}
