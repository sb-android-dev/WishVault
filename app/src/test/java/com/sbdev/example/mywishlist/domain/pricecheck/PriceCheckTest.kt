package com.sbdev.example.mywishlist.domain.pricecheck

import com.sbdev.example.mywishlist.domain.model.WishItem
import com.sbdev.example.mywishlist.item
import com.sbdev.example.mywishlist.StubWishItemRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PriceCheckTest {

    @Test
    fun `rules classify changes to the cent`() {
        assertEquals(PriceChange.DROPPED, PriceCheckRules.evaluate(599.0, 549.0))
        assertEquals(PriceChange.INCREASED, PriceCheckRules.evaluate(599.0, 649.0))
        assertEquals(PriceChange.UNCHANGED, PriceCheckRules.evaluate(599.0, 599.001))
        assertEquals(PriceChange.NOT_FOUND, PriceCheckRules.evaluate(599.0, null))
    }

    @Test
    fun `page prices count only in the item's currency or without one`() {
        assertEquals(true, PriceCheckRules.accepts(PagePrice(10.0, "INR"), "INR"))
        assertEquals(true, PriceCheckRules.accepts(PagePrice(10.0, null), "INR"))
        assertEquals(true, PriceCheckRules.accepts(PagePrice(10.0, "inr"), "INR"))
        assertEquals(false, PriceCheckRules.accepts(PagePrice(10.0, "USD"), "INR"))
    }

    /** Records what the runner asked for; the real rules are covered by the repository tests. */
    private class FakeItems(private val due: List<WishItem>) : StubWishItemRepository() {
        var askedCheckedBefore: Long? = null
        var askedLimit: Int? = null
        val recorded = mutableListOf<Pair<Long, Double?>>()

        override suspend fun itemsDueForPriceCheck(checkedBefore: Long, limit: Int): List<WishItem> {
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
        val summary = PriceCheckRunner(items, { prices[it] }, now = { 1_000_000_000L }).run(appCurrency = "INR")

        assertEquals(PriceCheckRunner.Summary(checked = 4, dropped = 1, increased = 1, notFound = 1), summary)
        assertEquals(listOf(1L to 549.0, 2L to 453.0, 3L to null, 4L to 50.0), items.recorded)
        assertEquals(1_000_000_000L - PriceCheckRunner.MIN_INTERVAL_MS, items.askedCheckedBefore)
        assertEquals(PriceCheckRunner.MAX_ITEMS_PER_RUN, items.askedLimit)
    }

    @Test
    fun `other currencies and extractor failures count as no price`() = runTest {
        val items = FakeItems(
            listOf(
                linked(1, 20.0, "https://www.amazon.com/dp/A", currency = "INR"),
                linked(2, 30.0, "https://broken.example.com/p"),
            )
        )
        val source = ProductPriceSource { url ->
            if (url.contains("amazon")) PagePrice(10.0, "USD") else error("parser crashed")
        }
        PriceCheckRunner(items, source, now = { 0L }).run(appCurrency = "INR")
        assertEquals(listOf(1L to null, 2L to null), items.recorded)
    }

    @Test
    fun `forced run ignores the minimum interval`() = runTest {
        val items = FakeItems(emptyList())
        PriceCheckRunner(items, { null }, now = { 5_000L }).run(appCurrency = "INR", force = true)
        assertEquals(5_000L, items.askedCheckedBefore)
    }

    @Test
    fun `item without a normalized link is recorded as not found`() = runTest {
        val items = FakeItems(listOf(item(7, price = 10.0)))
        var calls = 0
        PriceCheckRunner(items, { calls++; null }, now = { 0L }).run(appCurrency = "INR")
        assertEquals(0, calls)
        assertNull(items.recorded.single().second)
    }
}
