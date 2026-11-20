package com.sbdev.example.mywishlist.data.linkpreview

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

data class LinkPreview(
    val title: String,
    val imageUrl: String,
    val siteName: String,
    val description: String,
)

/**
 * Loads a product page and extracts its title and image (see [ProductPageParser]).
 *
 * Shops such as Amazon answer bare HTTP-library requests with a bot-check page, so the request
 * carries the headers a mobile browser would send. Some requests can still be blocked; the caller
 * treats null as "couldn't load details".
 */
@Singleton
class LinkPreviewFetcher @Inject constructor() {

    suspend fun fetch(url: String): LinkPreview? = withContext(Dispatchers.IO) {
        try {
            val doc = Jsoup.connect(url)
                .userAgent(USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-IN,en;q=0.9")
                .followRedirects(true) // cookies set during redirects are carried along
                .timeout(TIMEOUT_MS)
                .maxBodySize(MAX_BODY_BYTES)
                .get()
            ProductPageParser.parse(doc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
        const val TIMEOUT_MS = 15_000
        const val MAX_BODY_BYTES = 4 * 1024 * 1024
    }
}
