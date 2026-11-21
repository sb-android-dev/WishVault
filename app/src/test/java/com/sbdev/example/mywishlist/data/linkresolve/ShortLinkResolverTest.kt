package com.sbdev.example.mywishlist.data.linkresolve

import com.sbdev.example.mywishlist.domain.url.ResolveResult
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class ShortLinkResolverTest {

    private lateinit var server: MockWebServer

    /** On localhost, paths under /s/ play the role of short links. */
    private val resolver by lazy {
        ShortLinkResolver(
            client = ShortLinkResolver.defaultClient(),
            userAgent = "WishVault/test",
            isShortLink = { it.encodedPath.startsWith("/s/") },
        )
    }

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.shutdown() }

    private fun url(path: String) = server.url(path).toString()
    private fun redirect(location: String, code: Int = 301) = MockResponse().setResponseCode(code).setHeader("Location", location)
    private fun html(body: String) = MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html").setBody(body)

    @Test
    fun `stops at the first store product without fetching it`() = runTest {
        val product = "https://www.flipkart.com/hrx/p/itmcb3376dd91ea7?pid=TKPH4ZMPYVEPJ87G&lid=X"
        server.enqueue(redirect(product))
        assertEquals(ResolveResult.Resolved(product), resolver.resolve(url("/s/IlOuTYNNNN")))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `follows relative redirects across hops`() = runTest {
        server.enqueue(redirect("/s/second", code = 302))
        server.enqueue(redirect("https://www.amazon.in/dp/B0DK1HNNKH?ref=share"))
        assertEquals(ResolveResult.Resolved("https://www.amazon.in/dp/B0DK1HNNKH?ref=share"), resolver.resolve(url("/s/first")))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `non-store target resolves to the final page`() = runTest {
        server.enqueue(redirect("/shop/item/42"))
        server.enqueue(html("<html></html>"))
        assertEquals(ResolveResult.Resolved(url("/shop/item/42")), resolver.resolve(url("/s/abc")))
    }

    @Test
    fun `200 landing page falls back to og url, canonical or meta refresh`() = runTest {
        server.enqueue(html("""<html><head><meta property="og:url" content="https://www.flipkart.com/x/p/itm111?pid=A1"></head></html>"""))
        assertEquals(ResolveResult.Resolved("https://www.flipkart.com/x/p/itm111?pid=A1"), resolver.resolve(url("/s/og")))

        server.enqueue(html("""<html><head><link rel="canonical" href="/shop/canonical"></head></html>"""))
        assertEquals(ResolveResult.Resolved(url("/shop/canonical")), resolver.resolve(url("/s/canonical")))

        server.enqueue(html("""<html><head><meta http-equiv="Refresh" content="0; URL='https://www.amazon.in/dp/B0DK1HNNKH'"></head></html>"""))
        assertEquals(ResolveResult.Resolved("https://www.amazon.in/dp/B0DK1HNNKH"), resolver.resolve(url("/s/refresh")))
    }

    @Test
    fun `short landing page without a target is permanent`() = runTest {
        server.enqueue(html("<html><body>Link expired</body></html>"))
        assertEquals(ResolveResult.Permanent, resolver.resolve(url("/s/dead")))
    }

    @Test
    fun `redirect loops and too many hops are permanent`() = runTest {
        server.enqueue(redirect("/s/b"))
        server.enqueue(redirect("/s/a"))
        assertEquals(ResolveResult.Permanent, resolver.resolve(url("/s/a")))

        repeat(ShortLinkResolver.MAX_HOPS) { server.enqueue(redirect("/s/hop$it")) }
        assertEquals(ResolveResult.Permanent, resolver.resolve(url("/s/start")))
    }

    @Test
    fun `client errors are permanent, server errors and rate limits are retryable`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(ResolveResult.Permanent, resolver.resolve(url("/s/missing")))
        server.enqueue(MockResponse().setResponseCode(503))
        assertEquals(ResolveResult.Retryable, resolver.resolve(url("/s/busy")))
        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(ResolveResult.Retryable, resolver.resolve(url("/s/limited")))
    }

    @Test
    fun `network failure is retryable and junk input is permanent`() = runTest {
        val unreachable = url("/s/offline")
        server.shutdown()
        assertEquals(ResolveResult.Retryable, resolver.resolve(unreachable))
        assertEquals(ResolveResult.Permanent, resolver.resolve("not a url"))
    }

    @Test
    fun `sends our user agent and never forwards cookies`() = runTest {
        server.enqueue(redirect("/s/next").setHeader("Set-Cookie", "session=secret"))
        server.enqueue(redirect("https://www.amazon.in/dp/B0DK1HNNKH"))
        resolver.resolve(url("/s/start"))
        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals("WishVault/test", first.getHeader("User-Agent"))
        assertNull(second.getHeader("Cookie"))
    }
}
