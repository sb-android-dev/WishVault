package com.sbdev.project.wishvault.data.linkpreview

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class LinkPreviewFetcherTest {

    private lateinit var server: MockWebServer
    private val fetcher = LinkPreviewFetcher(LinkPreviewFetcher.defaultClient())

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.shutdown() }

    private fun html(body: String) = MockResponse().setResponseCode(200)
        .setHeader("Content-Type", "text/html; charset=utf-8").setBody(body)

    @Test
    fun `follows redirects with their cookies and parses the final page`() = runTest {
        server.enqueue(MockResponse().setResponseCode(301).setHeader("Location", "/product")
            .setHeader("Set-Cookie", "session-id=abc; Path=/"))
        server.enqueue(html("""
            <html><head><title>Lamp</title>
            <meta property="og:image" content="/img/lamp.jpg">
            <script type="application/ld+json">{"@type":"Product","offers":{"price":"799","priceCurrency":"INR"}}</script>
            </head></html>"""))

        val preview = fetcher.fetch(server.url("/s/short").toString())!!

        assertEquals("Lamp", preview.title)
        assertEquals(server.url("/img/lamp.jpg").toString(), preview.imageUrl) // relative to the final URL
        assertEquals(799.0, preview.price!!, 0.0)
        assertEquals("INR", preview.currency)

        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals(true, first.getHeader("User-Agent")!!.contains("Mobile"))
        assertEquals("en-IN,en;q=0.9", first.getHeader("Accept-Language"))
        assertEquals("session-id=abc", second.getHeader("Cookie"))
    }

    @Test
    fun `cookies do not leak into the next fetch`() = runTest {
        server.enqueue(html("<html></html>").setHeader("Set-Cookie", "session-id=abc; Path=/"))
        server.enqueue(html("<html></html>"))
        fetcher.fetch(server.url("/one").toString())
        fetcher.fetch(server.url("/two").toString())
        server.takeRequest()
        assertNull(server.takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `errors, non-html responses and bad input give null`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("missing"))
        assertNull(fetcher.fetch(server.url("/missing").toString()))

        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "image/jpeg").setBody("binary"))
        assertNull(fetcher.fetch(server.url("/photo.jpg").toString()))

        assertNull(fetcher.fetch("not a url"))
    }

    @Test
    fun `network failure gives null`() = runTest {
        val url = server.url("/down").toString()
        server.shutdown()
        assertNull(fetcher.fetch(url))
    }

    @Test
    fun `404 and 410 are a dead link, refusals are blocked, other errors failed`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(PageFetch.Gone, fetcher.fetchPage(server.url("/p/1").toString()))
        server.enqueue(MockResponse().setResponseCode(410))
        assertEquals(PageFetch.Gone, fetcher.fetchPage(server.url("/p/1").toString()))
        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(PageFetch.Blocked, fetcher.fetchPage(server.url("/p/1").toString()))
        server.enqueue(MockResponse().setResponseCode(500))
        assertEquals(PageFetch.Failed, fetcher.fetchPage(server.url("/p/1").toString()))
        server.enqueue(html("""<html><body><form action="/errors/validateCaptcha"></form></body></html>"""))
        assertEquals(PageFetch.Blocked, fetcher.fetchPage(server.url("/p/1").toString()))
        assertEquals(PageFetch.Failed, fetcher.fetchPage("not a url"))
    }

    @Test
    fun `a product link redirected to the home or search page is a dead link`() = runTest {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/"))
        server.enqueue(html("<html><head><title>Shop</title></head></html>"))
        assertEquals(PageFetch.Gone, fetcher.fetchPage(server.url("/dp/B0OLD").toString()))

        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/search?q=lamp"))
        server.enqueue(html("<html><head><title>Results</title></head></html>"))
        assertEquals(PageFetch.Gone, fetcher.fetchPage(server.url("/p/lamp").toString()))

        // A redirect to another product page is fine.
        server.enqueue(MockResponse().setResponseCode(301).setHeader("Location", "/p/lamp-v2"))
        server.enqueue(html("<html><head><title>Lamp v2</title></head></html>"))
        assertEquals("Lamp v2", (fetcher.fetchPage(server.url("/p/lamp").toString()) as PageFetch.Page).preview.title)
    }
}
