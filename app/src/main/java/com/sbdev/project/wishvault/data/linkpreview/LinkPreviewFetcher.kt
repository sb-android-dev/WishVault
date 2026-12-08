package com.sbdev.project.wishvault.data.linkpreview

import com.sbdev.project.wishvault.product.page.LinkPreview
import com.sbdev.project.wishvault.product.page.ProductPageParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tier 1 extractor: loads a product page over HTTP (OkHttp) and extracts title, image and price
 * with Jsoup (see [ProductPageParser]).
 *
 * Shops such as Amazon answer bare HTTP-library requests with a bot-check page, so the request
 * carries the headers a mobile browser would send, and cookies set during redirects are kept for
 * that one fetch only. Some requests can still be blocked; the caller treats null as
 * "couldn't load details".
 */
/** What loading a product page gave. */
sealed interface PageFetch {
    data class Page(val preview: LinkPreview) : PageFetch

    /** The product is gone: HTTP 404/410, or the shop redirected to its home or search page. */
    data object Gone : PageFetch

    /** The shop refused: a bot check, 403, 429 or 503. */
    data object Blocked : PageFetch

    /** Anything else: offline, timeout, a server error, not a web page. */
    data object Failed : PageFetch
}

@Singleton
class LinkPreviewFetcher(private val baseClient: OkHttpClient) {

    @Inject constructor() : this(defaultClient())

    /** The page's details, or null if it couldn't be read for any reason. */
    suspend fun fetch(url: String): LinkPreview? = (fetchPage(url) as? PageFetch.Page)?.preview

    /** The page's details, or why there are none (the price checker tells dead links apart). */
    suspend fun fetchPage(url: String): PageFetch = withContext(Dispatchers.IO) {
        val request = runCatching {
            Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-IN,en;q=0.9")
                .get()
                .build()
        }.getOrNull() ?: return@withContext PageFetch.Failed

        // A fresh cookie jar per fetch: cookies follow this page's redirects and nothing else.
        val client = baseClient.newBuilder().cookieJar(InMemoryCookieJar()).build()
        try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    404, 410 -> return@withContext PageFetch.Gone
                    403, 429, 503, 529 -> return@withContext PageFetch.Blocked
                }
                if (!response.isSuccessful) return@withContext PageFetch.Failed
                if (redirectedAway(request.url, response.request.url, redirected = response.priorResponse != null)) {
                    return@withContext PageFetch.Gone
                }
                val type = response.body?.contentType()
                if (type != null && type.subtype != "html" && type.subtype != "xhtml+xml") return@withContext PageFetch.Failed
                val html = response.peekBody(MAX_BODY_BYTES).string()
                ProductPageParser.parse(Jsoup.parse(html, response.request.url.toString()))
                    ?.let { PageFetch.Page(it) } ?: PageFetch.Blocked // a bot-check page
            }
        } catch (e: IOException) {
            PageFetch.Failed
        }
    }

    private class InMemoryCookieJar : CookieJar {
        private val cookies = mutableListOf<Cookie>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(this) {
                this.cookies.removeAll { old -> cookies.any { it.name == old.name && it.domain == old.domain && it.path == old.path } }
                this.cookies += cookies
            }
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            synchronized(this) { cookies.filter { it.matches(url) && it.expiresAt > System.currentTimeMillis() } }
    }

    companion object {
        /**
         * A product link that redirects to the shop's home or search page: the product is gone
         * (shops do this instead of answering 404).
         */
        fun redirectedAway(asked: HttpUrl, landed: HttpUrl, redirected: Boolean): Boolean {
            if (!redirected) return false
            fun isProduct(url: HttpUrl) = url.encodedPath.trim('/').isNotEmpty()
            val path = landed.encodedPath.trim('/').lowercase()
            val home = path.isEmpty() || path in setOf("home", "index.html", "in", "en", "en-in")
            val search = path in setOf("s", "search") || path.startsWith("search/")
            return isProduct(asked) && (home || search)
        }

        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
        private const val MAX_BODY_BYTES = 4L * 1024 * 1024
        private const val TIMEOUT_SECONDS = 15L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS * 2, TimeUnit.SECONDS)
            .build()
    }
}
