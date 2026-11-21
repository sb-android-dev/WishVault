package com.sbdev.example.mywishlist.data.linkpreview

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

data class LinkPreview(
    val title: String,
    val imageUrl: String,
    val siteName: String,
    val description: String,
    /** Price shown on the page, if found. */
    val price: Double? = null,
    /** ISO 4217 code of [price], if known. */
    val currency: String? = null,
)

/**
 * Tier 1 extractor: loads a product page over HTTP (OkHttp) and extracts title, image and price
 * with Jsoup (see [ProductPageParser]).
 *
 * Shops such as Amazon answer bare HTTP-library requests with a bot-check page, so the request
 * carries the headers a mobile browser would send, and cookies set during redirects are kept for
 * that one fetch only. Some requests can still be blocked; the caller treats null as
 * "couldn't load details".
 */
@Singleton
class LinkPreviewFetcher(private val baseClient: OkHttpClient) {

    @Inject constructor() : this(defaultClient())

    suspend fun fetch(url: String): LinkPreview? = withContext(Dispatchers.IO) {
        val request = runCatching {
            Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-IN,en;q=0.9")
                .get()
                .build()
        }.getOrNull() ?: return@withContext null

        // A fresh cookie jar per fetch: cookies follow this page's redirects and nothing else.
        val client = baseClient.newBuilder().cookieJar(InMemoryCookieJar()).build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val type = response.body?.contentType()
                if (type != null && type.subtype != "html" && type.subtype != "xhtml+xml") return@withContext null
                val html = response.peekBody(MAX_BODY_BYTES).string()
                ProductPageParser.parse(Jsoup.parse(html, response.request.url.toString()))
            }
        } catch (e: IOException) {
            null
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
