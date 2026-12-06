package com.sbdev.project.wishvault.data.linkpreview

import com.sbdev.project.wishvault.product.page.Availability
import com.sbdev.project.wishvault.product.page.LinkPreview
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductPageFetcherTest {

    private val withPrice = LinkPreview("Buds", "https://img/buds.jpg", "Amazon.in", "", price = 1899.0, currency = "INR")
    private val noPrice = withPrice.copy(price = null, currency = null)
    private val rendered = LinkPreview("Buds (rendered)", "https://img/r.jpg", "", "", price = 1799.0, currency = "INR")

    private class Recording(private val result: LinkPreview?) : PageSource {
        val calls = mutableListOf<String>()
        override suspend fun fetch(url: String): LinkPreview? = result.also { calls += url }
    }

    /** Tier 1: the page, or [failure] when there's none. */
    private fun http(result: LinkPreview?, failure: PageFetch = PageFetch.Blocked) =
        HttpPageSource { result?.let { PageFetch.Page(it) } ?: failure }

    @Test
    fun `tier 1 with a price never opens the browser`() = runTest {
        val browser = Recording(rendered)
        val result = ProductPageFetcher(http(withPrice), browser).fetch("https://www.amazon.in/dp/B0FMDL81GS")
        assertEquals(withPrice, result)
        assertTrue(browser.calls.isEmpty())
    }

    @Test
    fun `blocked amazon page falls back to the browser`() = runTest {
        val browser = Recording(rendered)
        val result = ProductPageFetcher(http(null), browser).fetch("https://amzn.in/d/0gcOet4p")
        assertEquals(rendered, result)
        assertEquals(listOf("https://amzn.in/d/0gcOet4p"), browser.calls)
    }

    @Test
    fun `missing price takes the browser's price and keeps tier 1 details`() = runTest {
        val result = ProductPageFetcher(http(noPrice), Recording(rendered))
            .fetch("https://www.flipkart.com/hrx-track-pants/p/itm123")!!
        assertEquals("Buds", result.title)
        assertEquals("https://img/buds.jpg", result.imageUrl)
        assertEquals(1799.0, result.price!!, 0.0)
        assertEquals("INR", result.currency)
    }

    @Test
    fun `browser failure keeps whatever tier 1 found`() = runTest {
        val result = ProductPageFetcher(http(noPrice), Recording(null)).fetch("https://www.amazon.in/dp/B0FMDL81GS")
        assertEquals(noPrice, result)
    }

    @Test
    fun `other shops never use the browser`() = runTest {
        val browser = Recording(rendered)
        val result = ProductPageFetcher(http(null), browser).fetch("https://www.myntra.com/shirts/123/buy")
        assertNull(result)
        assertTrue(browser.calls.isEmpty())
    }

    @Test
    fun `browser fallback covers amazon and flipkart including short links`() {
        listOf(
            "https://www.amazon.in/dp/B0FMDL81GS", "https://www.amazon.co.uk/dp/B0FMDL81GS", "https://amzn.in/d/0gcOet4p",
            "https://amzn.to/3abc", "https://a.co/d/xyz", "https://www.flipkart.com/x/p/itm1",
            "https://dl.flipkart.com/s/abc", "https://fkrt.it/abc",
        ).forEach { assertTrue(it, ProductPageFetcher.usesBrowserFallback(it)) }
        listOf("https://www.myntra.com/x", "https://bit.ly/abc", "not a link", "")
            .forEach { assertFalse(it, ProductPageFetcher.usesBrowserFallback(it)) }
    }

    @Test
    fun `a dead link or an out-of-stock page never opens the browser`() = runTest {
        val browser = Recording(rendered)
        val gone = ProductPageFetcher(http(null, failure = PageFetch.Gone), browser).fetchPage("https://www.amazon.in/dp/B0OLD")
        assertEquals(PageFetch.Gone, gone)
        val soldOut = noPrice.copy(availability = Availability.OUT_OF_STOCK)
        assertEquals(PageFetch.Page(soldOut), ProductPageFetcher(http(soldOut), browser).fetchPage("https://www.flipkart.com/x/p/itm1"))
        assertTrue(browser.calls.isEmpty())
    }

    @Test
    fun `the browser's availability wins in a merge`() {
        val merged = ProductPageFetcher.merge(noPrice.copy(availability = Availability.IN_STOCK), rendered.copy(price = null, availability = Availability.OUT_OF_STOCK))
        assertEquals(Availability.OUT_OF_STOCK, merged.availability)
    }

    @Test
    fun `merge fills blanks from the browser`() {
        val sparse = LinkPreview("", "", "", "", price = null)
        val merged = ProductPageFetcher.merge(sparse, rendered)
        assertEquals("Buds (rendered)", merged.title)
        assertEquals("https://img/r.jpg", merged.imageUrl)
        assertEquals(1799.0, merged.price!!, 0.0)
    }
}
