package com.sbdev.example.mywishlist.domain.url

import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest

enum class Store { AMAZON, FLIPKART, OTHER }

/**
 * A product link reduced to its essentials.
 *
 * @property url Cleaned link that still opens the product in a browser (tracking removed).
 * @property productKey Canonical identity of the product; equal for every link to the same
 *   product on the same store (e.g. different slugs or tracking parameters).
 * @property productHash SHA-256 (lowercase hex) of [productKey]; used to deduplicate tracking.
 */
data class NormalizedProductUrl(
    val url: String,
    val productKey: String,
    val store: Store,
) {
    val productHash: String get() = ProductUrlNormalizer.sha256(productKey)
}

/**
 * Normalizes shared/pasted product links so the same product always maps to the same
 * [NormalizedProductUrl.productHash]. Pure Kotlin (no Android types) so it is unit-testable.
 *
 * Short links (amzn.to, fkrt.it, …) need a network redirect to resolve and are only cleaned here.
 */
object ProductUrlNormalizer {

    /**
     * Cross-site click-tracking parameters, removed from every link (compared lowercase).
     * Amazon and Flipkart links are rebuilt from their product IDs, so store-specific
     * parameters don't need listing here.
     */
    private val trackingParams = setOf(
        "ref", "ref_", "tag", "fbclid", "gclid", "gclsrc", "dclid", "msclkid", "yclid", "igshid",
        "twclid", "ttclid", "mc_cid", "mc_eid", "_ga", "_gl", "srsltid", "affid", "cmpid",
    )
    private val trackingPrefixes = listOf("utm_")

    private val asinPatterns = listOf(
        Regex("""/dp/([A-Z0-9]{10})(?:[/?]|$)""", RegexOption.IGNORE_CASE),
        Regex("""/gp/product/([A-Z0-9]{10})(?:[/?]|$)""", RegexOption.IGNORE_CASE),
        Regex("""/gp/aw/d/([A-Z0-9]{10})(?:[/?]|$)""", RegexOption.IGNORE_CASE),
        Regex("""/gp/offer-listing/([A-Z0-9]{10})(?:[/?]|$)""", RegexOption.IGNORE_CASE),
        Regex("""/exec/obidos/(?:asin|ASIN)/([A-Z0-9]{10})(?:[/?]|$)""", RegexOption.IGNORE_CASE),
        Regex("""/o/ASIN/([A-Z0-9]{10})(?:[/?]|$)""", RegexOption.IGNORE_CASE),
    )
    private val flipkartItem = Regex("""/p/(itm[a-z0-9]+)""", RegexOption.IGNORE_CASE)

    /** Returns null for blank input or anything that isn't an http(s) link with a host. */
    fun normalize(input: String): NormalizedProductUrl? {
        val raw = input.trim().takeIf { it.isNotEmpty() } ?: return null
        val withScheme = if (raw.contains("://")) raw else "https://$raw"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        // Product links never carry credentials; this also rejects "mailto:a@b.com" turned into
        // "https://mailto:a@b.com" by the scheme fallback above.
        if (uri.rawUserInfo != null) return null
        val host = uri.host?.lowercase()?.let(::stripHostPrefixes)?.takeIf { it.isNotEmpty() } ?: return null
        val path = uri.rawPath.orEmpty()
        val params = parseQuery(uri.rawQuery)

        return when {
            isAmazon(host) -> amazon(host, path, params)
            isFlipkart(host) -> flipkart(path, params)
            else -> null
        } ?: generic(host, uri.port, path, params)
    }

    /** Hosts whose links are redirects to the real page and must be resolved before hashing. */
    private val shortLinkHosts = setOf(
        "amzn.to", "amzn.in", "amzn.eu", "amzn.asia", "a.co",
        "fkrt.it", "fkrt.co", "fkrt.cc", "myntr.it",
        "bit.ly", "tinyurl.com", "t.co", "cutt.ly", "rb.gy", "is.gd", "ow.ly", "shorturl.at",
    )

    /** True for shortened links (amzn.in/d/…, dl.flipkart.com/s/…, bit.ly/…) that hide the product. */
    fun isShortLink(input: String): Boolean {
        val raw = input.trim().takeIf { it.isNotEmpty() } ?: return false
        val uri = runCatching { URI(if (raw.contains("://")) raw else "https://$raw") }.getOrNull() ?: return false
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return false
        return host in shortLinkHosts || (host == "dl.flipkart.com" && uri.rawPath.orEmpty().startsWith("/s/"))
    }

    /** Convenience: hash of the normalized link, or null if [input] isn't a usable link. */
    fun productHash(input: String): String? = normalize(input)?.productHash

    fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /* ---------------------------------------------------------------------------------- */

    private fun amazon(host: String, path: String, params: List<Pair<String, String>>): NormalizedProductUrl? {
        val asin = asinPatterns.firstNotNullOfOrNull { it.find(path)?.groupValues?.get(1) }?.uppercase()
            ?: params.firstOrNull { it.first.equals("asin", ignoreCase = true) }?.second?.uppercase()
                ?.takeIf { it.matches(Regex("[A-Z0-9]{10}")) }
            ?: return null
        val store = host.removePrefix("smile.") // smile.amazon.com was retired; same catalogue
        return NormalizedProductUrl(
            url = "https://www.$store/dp/$asin",
            productKey = "amazon:$store:$asin",
            store = Store.AMAZON,
        )
    }

    private fun flipkart(path: String, params: List<Pair<String, String>>): NormalizedProductUrl? {
        val item = flipkartItem.find(path)?.groupValues?.get(1)?.lowercase() ?: return null
        val pid = params.firstOrNull { it.first.equals("pid", ignoreCase = true) }?.second?.uppercase()
        // dl.flipkart.com/dl/<slug>/p/<itm> is the app deep-link form of www.flipkart.com/<slug>/p/<itm>.
        val cleanPath = trimTrailingSlash(path.removePrefix("/dl"))
        return NormalizedProductUrl(
            url = "https://www.flipkart.com$cleanPath" + (pid?.let { "?pid=$it" } ?: ""),
            productKey = "flipkart:$item" + (pid?.let { ":$it" } ?: ""),
            store = Store.FLIPKART,
        )
    }

    private fun generic(host: String, port: Int, path: String, params: List<Pair<String, String>>): NormalizedProductUrl {
        val kept = params.filterNot { (name, _) -> isTracking(name) }
            .sortedWith(compareBy({ it.first }, { it.second }))
        val query = kept.joinToString("&") { (name, value) -> if (value.isEmpty()) name else "$name=$value" }
        val portPart = if (port == -1 || port == 80 || port == 443) "" else ":$port"
        val base = "$host$portPart${trimTrailingSlash(path)}" + if (query.isEmpty()) "" else "?$query"
        return NormalizedProductUrl(url = "https://$base", productKey = base, store = Store.OTHER)
    }

    private fun stripHostPrefixes(host: String): String = host.removePrefix("www.").removePrefix("m.")

    private fun isAmazon(host: String) = host.removePrefix("smile.").startsWith("amazon.")

    private fun isFlipkart(host: String) = host == "flipkart.com" || host == "dl.flipkart.com"

    private fun isTracking(name: String): Boolean {
        val key = decode(name).lowercase()
        return key in trackingParams || trackingPrefixes.any { key.startsWith(it) }
    }

    private fun trimTrailingSlash(path: String): String =
        if (path.length > 1) path.trimEnd('/') else ""

    /** Keeps raw (still-encoded) names and values so the output stays a valid URL. */
    private fun parseQuery(rawQuery: String?): List<Pair<String, String>> =
        rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.map { part ->
            val index = part.indexOf('=')
            if (index < 0) part to "" else part.substring(0, index) to part.substring(index + 1)
        }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
