package com.sbdev.project.wishvault.domain.pricecheck

import com.sbdev.project.wishvault.product.price.PagePrice
import com.sbdev.project.wishvault.product.price.PriceChange
import com.sbdev.project.wishvault.product.price.PriceCheckRules
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.item
import com.sbdev.project.wishvault.StubWishItemRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PriceCheckTest {

    /** Records what the runner asked for; the real rules are covered by the repository tests. */
    private class FakeItems(private val due: List<WishItem>) : StubWishItemRepository() {
        var askedCheckedBefore: Long? = null
        var askedLimit: Int? = null
        val recorded = mutableListOf<Pair<Long, Double?>>()

        override suspend fun itemsDueForPriceCheck(checkedBefore: Long, limit: Int, onlyServerBlocked: Boolean): List<WishItem> {
            askedCheckedBefore = checkedBefore
            askedLimit = limit
            return due
        }
        override suspend fun recordPriceCheck(id: Long, newPrice: Double?, checkedAt: Long): PriceChange {
            recorded += id to newPrice
            val current = due.first { it.id == id }.price
            return PriceCheckRules.evaluate(current, newPrice)
        }
    }

    private fun linked(id: Long, price: Double, url: String, currency: String? = null) =
        item(id, price = price).copy(normalizedUrl = url, currency = currency)

    /** A shop whose pages show these prices (missing: a page without a price). */
    private fun shop(prices: Map<String, PagePrice>) =
        ProductPriceSource { url -> prices[url]?.let { PageRead.Found(it) } ?: PageRead.NoPrice }

    private fun runner(
        items: FakeItems,
        source: ProductPriceSource,
        now: Long = 1_000_000_000L,
        reporter: PriceReporter = PriceReporter { _, _, _, _ -> },
        onDrop: suspend (WishItem, Double) -> Unit = { _, _ -> },
    ) = PriceCheckRunner(items, source, now = { now }, pauseMs = { 0 }, onDrop = onDrop, reporter = reporter)

    @Test
    fun `runner records page prices and summarizes the run`() = runTest {
        val items = FakeItems(
            listOf(
                linked(1, 599.0, "https://www.amazon.in/dp/A"),       // drops
                linked(2, 440.0, "https://www.flipkart.com/p/itm1"),  // rises
                linked(3, 100.0, "https://shop.example.com/p/3"),     // page without a price
                linked(4, 50.0, "https://shop.example.com/p/4"),      // unchanged
            )
        )
        val prices = mapOf(
            "https://www.amazon.in/dp/A" to PagePrice(549.0, "INR"),
            "https://www.flipkart.com/p/itm1" to PagePrice(453.0, "INR"),
            "https://shop.example.com/p/4" to PagePrice(50.0, null),
        )
        val drops = mutableListOf<Pair<Long, Double>>()
        val summary = runner(items, shop(prices), onDrop = { item, new -> drops += item.id to new }).run(appCurrency = "INR")

        assertEquals(PriceCheckRunner.Summary(checked = 4, dropped = 1, increased = 1, notFound = 1), summary)
        assertEquals("only the drop is notified", listOf(1L to 549.0), drops)
        assertEquals(listOf(1L to 549.0, 2L to 453.0, 3L to null, 4L to 50.0), items.recorded)
        assertEquals(1_000_000_000L - PriceCheckRunner.MIN_INTERVAL_MS, items.askedCheckedBefore)
    }

    @Test
    fun `every page read is reported for sharing, failures are not`() = runTest {
        val items = FakeItems(
            listOf(
                linked(1, 599.0, "https://www.amazon.in/dp/A"),
                linked(2, 100.0, "https://shop.example.com/none"),
                linked(3, 100.0, "https://broken.example.com/p"),
                linked(4, 20.0, "https://www.amazon.com/dp/B", currency = "INR"),
            )
        )
        val source = ProductPriceSource { url ->
            when {
                "dp/A" in url -> PageRead.Found(PagePrice(549.0, "INR"))
                "dp/B" in url -> PageRead.Found(PagePrice(10.0, "USD"))
                "none" in url -> PageRead.NoPrice
                else -> PageRead.Failed
            }
        }
        val reported = mutableListOf<Pair<Long, PagePrice?>>()
        runner(items, source, now = 77L, reporter = { id, price, at, from ->
            assertEquals(77L, at)
            assertEquals(PriceSource.CHECK, from)
            reported += id to price
        }).run(appCurrency = "INR")

        // The USD price isn't this item's, but it is what the page shows: the server applies it
        // only to items in that currency.
        assertEquals(listOf(1L to PagePrice(549.0, "INR"), 2L to null, 4L to PagePrice(10.0, "USD")), reported)
        assertEquals(listOf(1L to 549.0, 2L to null, 3L to null, 4L to null), items.recorded)
    }

    @Test
    fun `extractor crashes count as failed reads`() = runTest {
        val items = FakeItems(listOf(linked(1, 30.0, "https://broken.example.com/p")))
        runner(items, { error("parser crashed") }).run(appCurrency = "INR")
        assertEquals(listOf(1L to null), items.recorded)
    }

    @Test
    fun `forced run ignores the minimum interval`() = runTest {
        val items = FakeItems(emptyList())
        runner(items, shop(emptyMap()), now = 5_000L).run(appCurrency = "INR", force = true)
        assertEquals(5_000L, items.askedCheckedBefore)
    }

    @Test
    fun `item without a normalized link is recorded as not found`() = runTest {
        val items = FakeItems(listOf(item(7, price = 10.0)))
        var calls = 0
        runner(items, { calls++; PageRead.NoPrice }, now = 0L).run(appCurrency = "INR")
        assertEquals(0, calls)
        assertNull(items.recorded.single().second)
    }

    @Test
    fun `signed in, only the items the server says are due`() = runTest {
        val items = FakeItems(listOf(linked(1, 10.0, "https://a.example/1"), linked(2, 10.0, "https://a.example/2")))
        runner(items, shop(emptyMap()), now = 100_000_000L).run(appCurrency = "INR", dueIds = setOf(2L))
        assertEquals(listOf(2L), items.recorded.map { it.first })
        assertEquals(100_000_000L - PriceCheckRunner.SERVER_DUE_GUARD_MS, items.askedCheckedBefore)
    }

    @Test
    fun `at most a few pages per shop and per run`() = runTest {
        val many = (1L..30L).map { id -> linked(id, 10.0, if (id <= 12) "https://www.amazon.in/dp/$id" else "https://shop$id.example/p") }
        val items = FakeItems(many)
        val summary = runner(items, shop(emptyMap())).run(appCurrency = "INR")
        assertEquals(PriceCheckRunner.MAX_ITEMS_PER_RUN, summary.checked)
        assertEquals(PriceCheckRunner.MAX_PER_STORE, items.recorded.count { it.first <= 12 })
    }

    @Test
    fun `a shop that keeps failing is left alone for the rest of the run`() = runTest {
        val items = FakeItems(
            (1L..5L).map { linked(it, 10.0, "https://www.flipkart.com/p/$it") } + linked(6, 10.0, "https://shop.example/p")
        )
        val asked = mutableListOf<String>()
        runner(items, { url -> asked += url; if ("flipkart" in url) PageRead.Failed else PageRead.NoPrice }).run(appCurrency = "INR")
        assertEquals(PriceCheckRunner.STORE_FAILURES, asked.count { "flipkart" in it })
        assertEquals("skipped items stay due", listOf(1L, 2L, 6L), items.recorded.map { it.first })
    }

    @Test
    fun `waits a random pause between pages, not before the first`() = runTest {
        val items = FakeItems(listOf(linked(1, 10.0, "https://a.example/1"), linked(2, 10.0, "https://b.example/2")))
        var pauses = 0
        PriceCheckRunner(items, shop(emptyMap()), now = { 0L }, pauseMs = { pauses++; 5_000L }).run(appCurrency = "INR")
        assertEquals(1, pauses)
        assertEquals(5_000L, testScheduler.currentTime)
    }

    @Test
    fun `a failing notification or report doesn't stop the run`() = runTest {
        val items = FakeItems(listOf(linked(1, 599.0, "https://a.example/1"), linked(2, 599.0, "https://b.example/2")))
        val summary = runner(
            items,
            { PageRead.Found(PagePrice(499.0, "INR")) },
            onDrop = { _, _ -> error("no notifications") },
            reporter = { _, _, _, _ -> error("database full") },
        ).run(appCurrency = "INR")
        assertEquals(2, summary.dropped)
        assertEquals(2, items.recorded.size)
    }

    @Test
    fun `a shop is the registrable domain of a link`() {
        assertEquals("amazon.in", PriceCheckRunner.storeOf("https://www.amazon.in/dp/B0"))
        assertEquals("amazon.co.uk", PriceCheckRunner.storeOf("https://www.amazon.co.uk/dp/B0"))
        assertEquals("flipkart.com", PriceCheckRunner.storeOf("https://dl.flipkart.com/s/x"))
        assertNull(PriceCheckRunner.storeOf(null))
    }
}
