package com.sbdev.project.wishvault.api.jobs

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The fetcher against a local HTTP server standing in for a shop. */
class HttpProductPriceFetcherTest {

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val base = "http://127.0.0.1:${server.address.port}"
    private val fetcher = HttpProductPriceFetcher()

    @AfterTest
    fun stop() = server.stop(0)

    private fun page(path: String, status: Int = 200, type: String = "text/html; charset=utf-8", body: String = "", headers: Map<String, String> = emptyMap(), check: (HttpExchange) -> Unit = {}) {
        server.createContext(path) { exchange ->
            check(exchange)
            headers.forEach { (k, v) -> exchange.responseHeaders.add(k, v) }
            exchange.responseHeaders.add("Content-Type", type)
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }

    private fun productHtml(price: String? = "1,299.00", currency: String = "INR") = """
        <html><head><title>Shoes</title>
        <meta property="og:title" content="Running Shoes">
        ${price?.let { """<meta property="product:price:amount" content="$it"><meta property="product:price:currency" content="$currency">""" }.orEmpty()}
        </head><body>Shoes</body></html>
    """.trimIndent()

    @Test
    fun `reads the price with the shared parser`() = runBlocking {
        var userAgent: String? = null
        page("/p/1", body = productHtml(), check = { userAgent = it.requestHeaders.getFirst("User-Agent") })
        assertEquals(FetchResult.Found(1299.0, "INR"), fetcher.fetch("$base/p/1"))
        assertEquals(true, userAgent?.contains("Mobile Safari"))
    }

    @Test
    fun `each request presents the next User-Agent`() = runBlocking {
        val seen = Collections.synchronizedList(mutableListOf<String>())
        page("/ua", body = productHtml(), check = { seen += it.requestHeaders.getFirst("User-Agent") })
        val rotating = HttpProductPriceFetcher(listOf("agent-a", "agent-b"))
        repeat(3) { rotating.fetch("$base/ua") }
        assertEquals(listOf("agent-a", "agent-b", "agent-a"), seen)
        assertEquals(5, HttpProductPriceFetcher.BROWSER_USER_AGENTS.toSet().size)
    }

    @Test
    fun `a product page without a price`() = runBlocking {
        page("/p/2", body = productHtml(price = null))
        assertEquals(FetchResult.NoPrice, fetcher.fetch("$base/p/2"))
    }

    @Test
    fun `follows redirects, keeping their cookies for that fetch`() = runBlocking {
        page("/short", status = 302, headers = mapOf("Location" to "$base/p/3", "Set-Cookie" to "session=abc; Path=/"))
        var cookie: String? = null
        page("/p/3", body = productHtml("499"), check = { cookie = it.requestHeaders.getFirst("Cookie") })
        assertEquals(FetchResult.Found(499.0, "INR"), fetcher.fetch("$base/short"))
        assertEquals(true, cookie?.contains("session=abc"))
    }

    @Test
    fun `bot checks and refusals are blocked`() = runBlocking {
        page("/captcha", body = """<html><body><form action="/errors/validateCaptcha"></form></body></html>""")
        page("/403", status = 403)
        page("/429", status = 429)
        page("/503", status = 503)
        page("/529", status = 529) // Flipkart's answer to bots
        assertEquals(FetchResult.Blocked("Not a product page (bot check?)"), fetcher.fetch("$base/captcha"))
        assertEquals(FetchResult.Blocked("HTTP 403"), fetcher.fetch("$base/403"))
        assertEquals(FetchResult.Blocked("HTTP 429"), fetcher.fetch("$base/429"))
        assertEquals(FetchResult.Blocked("HTTP 503"), fetcher.fetch("$base/503"))
        assertEquals(FetchResult.Blocked("HTTP 529"), fetcher.fetch("$base/529"))
    }

    @Test
    fun `other failures say why`() = runBlocking {
        page("/gone", status = 404)
        page("/image", type = "image/png", body = "png")
        assertEquals(FetchResult.Failed("HTTP 404"), fetcher.fetch("$base/gone"))
        assertEquals(FetchResult.Failed("Not an HTML page"), fetcher.fetch("$base/image"))
        assertEquals(FetchResult.Failed("Unusable link"), fetcher.fetch("not a url"))
        server.stop(0)
        assertEquals(true, fetcher.fetch("$base/p/1") is FetchResult.Failed)
    }
}
