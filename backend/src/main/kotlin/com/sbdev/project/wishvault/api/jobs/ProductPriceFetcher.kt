package com.sbdev.project.wishvault.api.jobs

import com.sbdev.project.wishvault.product.page.ProductPageParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.CookieManager
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

/** What loading a product page gave. */
sealed interface FetchResult {
    /** The page shows [price]; [currency] is an ISO 4217 code when the page says. */
    data class Found(val price: Double, val currency: String?) : FetchResult

    /** The product page loaded but shows no price (e.g. out of stock). */
    data object NoPrice : FetchResult

    /** The shop answered with a bot check or refused (403, 429, 503, 529); [reason] says which. */
    data class Blocked(val reason: String) : FetchResult

    /** Anything else: network error, other HTTP status, not an HTML page. */
    data class Failed(val reason: String) : FetchResult
}

/** Loads a product page and reads its price with the parser the app uses (product-parsing). */
fun interface ProductPriceFetcher {
    suspend fun fetch(url: String): FetchResult
}

/**
 * Plain HTTP fetch with the headers a browser sends, like the app's Tier 1 extractor. Each
 * request presents the next of [userAgents] in turn. Cookies set during redirects are kept for
 * that one fetch only.
 */
class HttpProductPriceFetcher(
    private val userAgents: List<String> = BROWSER_USER_AGENTS,
) : ProductPriceFetcher {

    init {
        require(userAgents.isNotEmpty()) { "At least one User-Agent is needed" }
    }

    private val nextAgent = AtomicInteger()

    /** The User-Agent for the next request. */
    internal fun userAgent(): String = userAgents[Math.floorMod(nextAgent.getAndIncrement(), userAgents.size)]

    override suspend fun fetch(url: String): FetchResult = withContext(Dispatchers.IO) {
        val request = try {
            HttpRequest.newBuilder(URI(url))
                .timeout(TIMEOUT)
                .header("User-Agent", userAgent())
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-IN,en;q=0.9")
                .GET()
                .build()
        } catch (e: Exception) {
            return@withContext FetchResult.Failed("Unusable link")
        }
        val client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(TIMEOUT)
            .cookieHandler(CookieManager())
            .build()
        try {
            client.use {
                val response = it.send(request, HttpResponse.BodyHandlers.ofInputStream())
                response.body().use { body ->
                    val status = response.statusCode()
                    when {
                        status in BLOCKED_STATUSES -> FetchResult.Blocked("HTTP $status")
                        status !in 200..299 -> FetchResult.Failed("HTTP $status")
                        !isHtml(response) -> FetchResult.Failed("Not an HTML page")
                        else -> {
                            val html = body.readNBytes(MAX_BODY_BYTES)
                            val doc = Jsoup.parse(ByteArrayInputStream(html), charset(response), response.uri().toString())
                            val page = ProductPageParser.parse(doc) ?: return@use FetchResult.Blocked("Not a product page (bot check?)")
                            page.price?.let { price -> FetchResult.Found(price, page.currency) } ?: FetchResult.NoPrice
                        }
                    }
                }
            }
        } catch (e: IOException) {
            FetchResult.Failed(e.javaClass.simpleName)
        }
    }

    private fun isHtml(response: HttpResponse<*>): Boolean {
        val type = response.headers().firstValue("Content-Type").orElse(null) ?: return true
        return type.contains("html", ignoreCase = true)
    }

    /** Charset from `Content-Type`; null lets Jsoup read it from the page's `<meta>`. */
    private fun charset(response: HttpResponse<*>): String? =
        response.headers().firstValue("Content-Type").orElse(null)
            ?.substringAfter("charset=", "")?.substringBefore(';')?.trim('"', ' ')?.takeIf { it.isNotEmpty() }

    companion object {
        /** Current desktop and mobile browsers; the parser reads both kinds of product page. */
        val BROWSER_USER_AGENTS = listOf(
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1",
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:131.0) Gecko/20100101 Firefox/131.0",
        )

        private const val MAX_BODY_BYTES = 4 * 1024 * 1024
        private val TIMEOUT: Duration = Duration.ofSeconds(20)
        /** Refusals of automated requests; 529 is what Flipkart answers bots with. */
        private val BLOCKED_STATUSES = setOf(403, 429, 503, 529)
    }
}
