package com.sbdev.project.wishvault.data.linkpreview

import com.sbdev.project.wishvault.product.page.LinkPreview
import com.sbdev.project.wishvault.domain.StoreInfo
import javax.inject.Inject
import javax.inject.Singleton

/** Something that can load a product page's details. */
fun interface PageSource {
    suspend fun fetch(url: String): LinkPreview?
}

/**
 * Hybrid product-page extractor used by the editor and the price checker.
 *
 * Tier 1 ([LinkPreviewFetcher], plain HTTP) is fast and handles most shops. For Amazon and Flipkart,
 * which often answer HTTP clients with a bot check or render the price with JavaScript, a missing
 * page or missing price falls back to Tier 2 ([WebViewPageExtractor], an off-screen browser).
 */
@Singleton
class ProductPageFetcher(private val http: PageSource, private val browser: PageSource) {

    @Inject constructor(http: LinkPreviewFetcher, browser: WebViewPageExtractor) :
        this(PageSource { http.fetch(it) }, PageSource { browser.fetch(it) })

    suspend fun fetch(url: String): LinkPreview? {
        val tier1 = http.fetch(url)
        if (tier1?.price != null || !usesBrowserFallback(url)) return tier1
        val tier2 = browser.fetch(url) ?: return tier1
        return merge(tier1, tier2)
    }

    companion object {
        private val browserStores = setOf("amazon", "flipkart")

        /** Shops whose pages need a real browser more often than not (incl. their short links). */
        fun usesBrowserFallback(url: String): Boolean = StoreInfo.from(url)?.key in browserStores

        /** Tier 1's details where it found them; Tier 2 supplies the price and fills the gaps. */
        fun merge(tier1: LinkPreview?, tier2: LinkPreview): LinkPreview {
            if (tier1 == null) return tier2
            return tier1.copy(
                title = tier1.title.ifBlank { tier2.title },
                imageUrl = tier1.imageUrl.ifBlank { tier2.imageUrl },
                siteName = tier1.siteName.ifBlank { tier2.siteName },
                description = tier1.description.ifBlank { tier2.description },
                price = tier2.price,
                currency = if (tier2.price != null) tier2.currency else tier1.currency,
            )
        }
    }
}
