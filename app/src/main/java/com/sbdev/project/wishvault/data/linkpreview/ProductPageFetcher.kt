package com.sbdev.project.wishvault.data.linkpreview

import com.sbdev.project.wishvault.product.page.Availability
import com.sbdev.project.wishvault.product.page.LinkPreview
import com.sbdev.project.wishvault.domain.StoreInfo
import javax.inject.Inject
import javax.inject.Singleton

/** Something that can load a product page's details. */
fun interface PageSource {
    suspend fun fetch(url: String): LinkPreview?
}

/** Loads a product page over HTTP, saying why when there are no details. */
fun interface HttpPageSource {
    suspend fun fetchPage(url: String): PageFetch
}

/**
 * Hybrid product-page extractor used by the editor and the price checker.
 *
 * Tier 1 ([LinkPreviewFetcher], plain HTTP) is fast and handles most shops. For Amazon and Flipkart,
 * which often answer HTTP clients with a bot check or render the price with JavaScript, a missing
 * page or missing price falls back to Tier 2 ([WebViewPageExtractor], an off-screen browser).
 */
@Singleton
class ProductPageFetcher(private val http: HttpPageSource, private val browser: PageSource) {

    @Inject constructor(http: LinkPreviewFetcher, browser: WebViewPageExtractor) :
        this(HttpPageSource { http.fetchPage(it) }, PageSource { browser.fetch(it) })

    suspend fun fetch(url: String): LinkPreview? = (fetchPage(url) as? PageFetch.Page)?.preview

    /**
     * The page's details or why there are none. A dead link (Gone) isn't tried in the browser:
     * the shop said so plainly. Nor is a page that says the product is out of stock.
     */
    suspend fun fetchPage(url: String): PageFetch {
        val tier1 = http.fetchPage(url)
        val preview = (tier1 as? PageFetch.Page)?.preview
        val settled = preview?.price != null || preview?.availability == Availability.OUT_OF_STOCK
        if (tier1 == PageFetch.Gone || settled || !usesBrowserFallback(url)) return tier1
        val tier2 = browser.fetch(url) ?: return tier1
        return PageFetch.Page(merge(preview, tier2))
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
                availability = tier2.availability ?: tier1.availability,
            )
        }
    }
}
