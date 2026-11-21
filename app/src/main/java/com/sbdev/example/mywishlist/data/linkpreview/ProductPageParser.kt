package com.sbdev.example.mywishlist.data.linkpreview

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Extracts title and product image from a fetched page. Pure (no network) so it is unit-testable.
 *
 * Image lookup order: Open Graph → Twitter card → `link[rel=image_src]` → JSON-LD `Product.image`
 * → store-specific markup (Amazon pages have no Open Graph image). A favicon is never used as the
 * product image.
 */
object ProductPageParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Returns null when the page is a bot-check/captcha page rather than the product. */
    fun parse(doc: Document): LinkPreview? {
        if (isBotCheck(doc)) return null
        val amazon = isAmazon(doc)

        val title = listOfNotNull(
            if (amazon) doc.selectFirst("#productTitle, #title")?.text() else null,
            meta(doc, "meta[property=og:title]"),
            meta(doc, "meta[name=twitter:title]"),
            doc.title(),
        ).map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()

        val image = listOfNotNull(
            metaUrl(doc, "meta[property=og:image]"),
            metaUrl(doc, "meta[name=og:image]"),
            metaUrl(doc, "meta[property=og:image:url]"),
            metaUrl(doc, "meta[name=twitter:image]"),
            metaUrl(doc, "meta[property=twitter:image]"),
            doc.selectFirst("link[rel=image_src]")?.absUrl("href"),
            jsonLdProductImage(doc),
            if (amazon) amazonImage(doc) else null,
        ).firstOrNull { it.startsWith("http") }.orEmpty()

        return LinkPreview(
            title = title,
            imageUrl = image,
            siteName = meta(doc, "meta[property=og:site_name]").orEmpty().trim(),
            description = (meta(doc, "meta[property=og:description]") ?: meta(doc, "meta[name=description]"))
                .orEmpty().trim(),
        )
    }

    /* ---------------------------------------------------------------------------------- */

    private fun meta(doc: Document, selector: String): String? =
        doc.selectFirst(selector)?.attr("content")?.takeIf { it.isNotBlank() }

    private fun metaUrl(doc: Document, selector: String): String? =
        doc.selectFirst(selector)?.absUrl("content")?.takeIf { it.isNotBlank() }

    private fun isAmazon(doc: Document): Boolean =
        runCatching { java.net.URI(doc.location()).host.orEmpty() }.getOrDefault("")
            .removePrefix("www.").removePrefix("m.").removePrefix("smile.")
            .startsWith("amazon.")

    /** Amazon (and similar) serve a captcha page with HTTP 200 to suspected bots. */
    private fun isBotCheck(doc: Document): Boolean =
        doc.selectFirst("form[action*=validateCaptcha], form[action*=Captcha], #captchacharacters") != null ||
            doc.text().contains("api-services-support@amazon.com")

    /**
     * Amazon product photo. Desktop pages: `#landingImage` with `data-old-hires` or the
     * `data-a-dynamic-image` size map. Mobile pages: `#main-image` with `data-a-hires`.
     */
    private fun amazonImage(doc: Document): String? {
        doc.selectFirst("#landingImage, #imgBlkFront, #ebooksImgBlkFront")?.let { img ->
            img.attr("data-old-hires").takeIf { it.startsWith("http") }?.let { return it }
            largestDynamicImage(img)?.let { return it }
            img.absUrl("src").takeIf { it.startsWith("http") }?.let { return it }
        }
        doc.selectFirst("img#main-image, img[id^=main-image]")?.let { img ->
            img.attr("data-a-hires").takeIf { it.startsWith("http") }?.let { return it }
            img.absUrl("src").takeIf { it.startsWith("http") }?.let { return it }
        }
        return null
    }

    /** `data-a-dynamic-image='{"https://…/a.jpg":[355,355],"https://…/b.jpg":[679,679]}'` → largest. */
    private fun largestDynamicImage(img: Element): String? {
        val raw = img.attr("data-a-dynamic-image").takeIf { it.isNotBlank() } ?: return null
        val map = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        return map.entries.maxByOrNull { (_, size) ->
            val dims = (size as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.toLongOrNull() }.orEmpty()
            dims.fold(1L) { acc, v -> acc * v }
        }?.key
    }

    private fun jsonLdProductImage(doc: Document): String? =
        doc.select("script[type=application/ld+json]").asSequence()
            .mapNotNull { runCatching { json.parseToJsonElement(it.data()) }.getOrNull() }
            .flatMap { products(it) }
            .mapNotNull { imageOf(it["image"]) }
            .firstOrNull()
            ?.let { absolutize(doc, it) }

    /** All `@type: Product` objects, including inside arrays and `@graph`. */
    private fun products(element: JsonElement): Sequence<JsonObject> = when (element) {
        is JsonArray -> element.asSequence().flatMap { products(it) }
        is JsonObject -> {
            val type = element["@type"]
            val isProduct = when (type) {
                is JsonPrimitive -> type.contentOrNull.equals("Product", ignoreCase = true)
                is JsonArray -> type.any { (it as? JsonPrimitive)?.contentOrNull.equals("Product", ignoreCase = true) }
                else -> false
            }
            val nested = element["@graph"]?.let { products(it) }.orEmpty()
            if (isProduct) sequenceOf(element) + nested else nested
        }
        else -> emptySequence()
    }

    /** `image` may be a URL string, an array of them, or an ImageObject with `url`. */
    private fun imageOf(element: JsonElement?): String? = when (element) {
        is JsonPrimitive -> element.contentOrNull?.takeIf { it.isNotBlank() }
        is JsonArray -> element.firstNotNullOfOrNull { imageOf(it) }
        is JsonObject -> imageOf(element["url"]) ?: imageOf(element["contentUrl"])
        else -> null
    }

    private fun absolutize(context: Element, url: String): String =
        if (url.startsWith("http")) url
        else runCatching { java.net.URI(context.baseUri()).resolve(url).toString() }.getOrDefault(url)
}
