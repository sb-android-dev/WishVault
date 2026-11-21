package com.sbdev.example.mywishlist.data.linkresolve

import com.sbdev.example.mywishlist.domain.url.LinkResolver
import com.sbdev.example.mywishlist.domain.url.ProductUrlNormalizer
import com.sbdev.example.mywishlist.domain.url.ResolveResult
import com.sbdev.example.mywishlist.domain.url.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Follows a short link's redirects one hop at a time and returns where it really points.
 *
 * - Stops as soon as the target is a product the normalizer recognizes (Amazon ASIN, Flipkart
 *   item), so store pages, which often block automated requests, are never fetched.
 * - If a short-link host answers 200 instead of redirecting (JavaScript/meta-refresh redirects),
 *   reads `og:url`, the canonical link or a meta refresh from the page.
 * - Never sends cookies; at most [MAX_HOPS] requests; loops are detected.
 *
 * @param isShortLink which URLs are short links (injectable for tests on localhost).
 */
class ShortLinkResolver(
    private val client: OkHttpClient,
    private val userAgent: String,
    private val isShortLink: (HttpUrl) -> Boolean = { ProductUrlNormalizer.isShortLink(it.toString()) },
) : LinkResolver {

    override suspend fun resolve(url: String): ResolveResult = withContext(Dispatchers.IO) {
        val start = url.trim().toHttpUrlOrNull() ?: return@withContext ResolveResult.Permanent
        follow(start)
    }

    private fun follow(start: HttpUrl): ResolveResult {
        var current = start
        val seen = mutableSetOf<String>()
        repeat(MAX_HOPS) {
            if (!seen.add(current.toString())) return ResolveResult.Permanent // redirect loop

            val response = try {
                client.newCall(request(current)).execute()
            } catch (e: IOException) {
                return ResolveResult.Retryable
            }
            response.use { r ->
                when {
                    r.isRedirect -> {
                        val next = r.header("Location")?.let { current.resolve(it) } ?: return ResolveResult.Permanent
                        if (isStoreProduct(next)) return ResolveResult.Resolved(next.toString())
                        current = next
                    }
                    r.isSuccessful -> {
                        if (!isShortLink(current)) return ResolveResult.Resolved(current.toString())
                        val target = targetFromPage(r, current) ?: return ResolveResult.Permanent
                        if (isStoreProduct(target) || !isShortLink(target)) return ResolveResult.Resolved(target.toString())
                        current = target
                    }
                    r.code == 429 || r.code >= 500 -> return ResolveResult.Retryable
                    else -> return ResolveResult.Permanent
                }
            }
        }
        return ResolveResult.Permanent // too many hops
    }

    private fun request(url: HttpUrl) = Request.Builder()
        .url(url)
        .header("User-Agent", userAgent)
        .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
        .get()
        .build()

    private fun isStoreProduct(url: HttpUrl): Boolean =
        ProductUrlNormalizer.normalize(url.toString())?.store.let { it != null && it != Store.OTHER }

    /** `og:url`, canonical link or meta refresh of a short-link landing page. */
    private fun targetFromPage(response: Response, base: HttpUrl): HttpUrl? {
        val html = runCatching { response.peekBody(MAX_PAGE_BYTES).string() }.getOrNull() ?: return null
        val doc = Jsoup.parse(html, base.toString())
        val candidates = listOfNotNull(
            doc.selectFirst("meta[property=og:url]")?.attr("content"),
            doc.selectFirst("link[rel=canonical]")?.attr("href"),
            doc.selectFirst("meta[http-equiv~=(?i)refresh]")?.attr("content")
                ?.let { refreshUrl.find(it)?.groupValues?.get(1) },
        )
        return candidates.asSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { base.resolve(it) }
            .firstOrNull { it != base }
    }

    companion object {
        const val MAX_HOPS = 8
        private const val MAX_PAGE_BYTES = 512L * 1024

        /** `content="0; url='https://…'"` → the URL. */
        private val refreshUrl = Regex("""(?i)url\s*=\s*['"]?([^'"\s;]+)""")
        private const val TIMEOUT_SECONDS = 10L

        /** No automatic redirects (we inspect each hop) and no cookie jar. */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS * 2, TimeUnit.SECONDS)
            .build()
    }
}
