package com.sbdev.example.mywishlist.data

import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sbdev.example.mywishlist.data.linkpreview.LinkPreviewFetcher
import com.sbdev.example.mywishlist.data.linkpreview.WebViewPageExtractor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Loads real product pages with the Tier 2 (WebView) extractor. Needs the network, so it only runs
 * when product links are passed in:
 *
 * `am instrument -w -e class …WebViewPageExtractorLiveTest -e liveUrls "https://…,https://…" …`
 *
 * Each result (and Tier 1's, for comparison) is logged under the tag `LiveExtract`.
 */
@RunWith(AndroidJUnit4::class)
class WebViewPageExtractorLiveTest {

    @Test
    fun extractsPricesFromLivePages() = runBlocking {
        val urls = InstrumentationRegistry.getArguments().getString("liveUrls")
            ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        assumeTrue("pass -e liveUrls to run", urls.isNotEmpty())

        val tier1 = LinkPreviewFetcher()
        val tier2 = WebViewPageExtractor(ApplicationProvider.getApplicationContext())
        val missing = mutableListOf<String>()
        for (url in urls) {
            val http = tier1.fetch(url)
            val started = System.currentTimeMillis()
            val browser = tier2.fetch(url)
            val ms = System.currentTimeMillis() - started
            Log.i(TAG, "URL $url")
            Log.i(TAG, "  tier1: price=${http?.price} ${http?.currency} title=${http?.title?.take(60)}")
            Log.i(TAG, "  tier2 (${ms}ms): price=${browser?.price} ${browser?.currency} " +
                "title=${browser?.title?.take(60)} image=${browser?.imageUrl?.take(80)}")
            if (browser?.price == null) missing += url
        }
        assertTrue("Tier 2 found no price for $missing", missing.isEmpty())
    }

    private companion object {
        const val TAG = "LiveExtract"
    }
}
