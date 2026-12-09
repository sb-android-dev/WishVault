package com.sbdev.project.wishvault.data.linkpreview

import com.sbdev.project.wishvault.product.page.LinkPreview
import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Tier 2 extractor: renders the product page in an off-screen [WebView], the way a browser would,
 * and reads it with `assets/product_extract.js`. Used for shops (Amazon, Flipkart) that block
 * plain HTTP fetches or only render the price with JavaScript; see [ProductPageFetcher].
 *
 * The WebView is laid out at a phone-sized viewport but never attached to a window. Images are not
 * downloaded (their URLs are still in the page). One page loads at a time.
 */
@Singleton
class WebViewPageExtractor @Inject constructor(@ApplicationContext private val context: Context) {

    private val mutex = Mutex()
    private val script by lazy { context.assets.open(SCRIPT_ASSET).bufferedReader().use { it.readText() } }

    suspend fun fetch(url: String): LinkPreview? = mutex.withLock {
        withContext(Dispatchers.Main) {
            val started = System.currentTimeMillis()
            val webView = createWebView() ?: return@withContext null
            try {
                extract(webView, url).also {
                    Log.d(TAG, "Tier 2 ${if (it?.price != null) "found a price" else "found no price"} " +
                        "in ${System.currentTimeMillis() - started} ms")
                }
            } finally {
                webView.stopLoading()
                webView.destroy()
            }
        }
    }

    private suspend fun extract(webView: WebView, url: String): LinkPreview? {
        val loaded = CompletableDeferred<Unit>()
        var failed = false // the page itself couldn't load (offline, DNS, TLS…)
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                loaded.complete(Unit)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    failed = true
                    loaded.complete(Unit)
                }
            }

            // Stay on the web page: never open the shop's app (intent://, flipkart://, …).
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.scheme != "http" && request.url.scheme != "https"
        }
        webView.loadUrl(url)

        var fields: RenderedPageFields? = null
        withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
            // A slow page (ads, trackers) may never "finish" but still have rendered the price.
            withTimeoutOrNull(PAGE_LOAD_TIMEOUT_MS) { loaded.await() }
            while (!failed) {
                fields = RenderedPageParser.parseFields(evaluate(webView, script))
                if (fields?.blocked == true || fields?.unavailable == true || fields?.settled == true || fields?.price?.isNotEmpty() == true) break
                delay(POLL_INTERVAL_MS) // the price is often rendered after the page "finishes"
            }
        }
        if (failed) return null
        val result = fields ?: RenderedPageParser.parseFields(evaluate(webView, script)) ?: return null
        Log.d(TAG, "Script read price='${result.price}' title=${if (result.title.isEmpty()) "none" else "found"} blocked=${result.blocked}")
        if (result.blocked) return null
        val html = RenderedPageParser.decodeJsString(evaluate(webView, "document.documentElement.outerHTML"))
        return RenderedPageParser.toPreview(result, html)
    }

    private suspend fun evaluate(webView: WebView, js: String): String? = suspendCancellableCoroutine { cont ->
        webView.evaluateJavascript(js) { value -> if (cont.isActive) cont.resume(value) }
    }

    @SuppressLint("SetJavaScriptEnabled") // our own script on the page the user asked for; no JS interface
    private fun createWebView(): WebView? = try {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.blockNetworkImage = true
            settings.loadsImagesAutomatically = false
            settings.mediaPlaybackRequiresUserGesture = true
            measure(
                View.MeasureSpec.makeMeasureSpec(VIEWPORT_WIDTH_PX, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEWPORT_HEIGHT_PX, View.MeasureSpec.EXACTLY),
            )
            layout(0, 0, VIEWPORT_WIDTH_PX, VIEWPORT_HEIGHT_PX)
        }
    } catch (e: Exception) {
        // No usable WebView (e.g. the WebView package is being updated): Tier 2 is unavailable.
        Log.w(TAG, "WebView unavailable", e)
        null
    }

    private companion object {
        const val TAG = "WishVault/Tier2"
        const val SCRIPT_ASSET = "product_extract.js"
        const val TOTAL_TIMEOUT_MS = 20_000L
        const val PAGE_LOAD_TIMEOUT_MS = 12_000L
        const val POLL_INTERVAL_MS = 600L
        const val VIEWPORT_WIDTH_PX = 1080
        const val VIEWPORT_HEIGHT_PX = 2400
    }
}
