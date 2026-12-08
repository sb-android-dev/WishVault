package com.sbdev.project.wishvault.product.page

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

        val availability = availability(doc, amazon)
        // An out-of-stock page's price is the last one it sold at (or a seller's leftover): not current.
        val price = if (availability == Availability.OUT_OF_STOCK) null
        else metaPrice(doc) ?: jsonLdPrice(doc) ?: microdataPrice(doc) ?: if (amazon) amazonPrice(doc) else null

        return LinkPreview(
            title = title,
            imageUrl = image,
            siteName = meta(doc, "meta[property=og:site_name]").orEmpty().trim(),
            description = (meta(doc, "meta[property=og:description]") ?: meta(doc, "meta[name=description]"))
                .orEmpty().trim(),
            price = price?.amount,
            currency = price?.currency,
            availability = availability,
        )
    }

    /**
     * Whether the product can be bought now. What the shopper sees wins: the store's own stock
     * line (Amazon's `#availability`, Flipkart's "Sold Out"), then structured data (JSON-LD offers,
     * microdata, Open Graph `product:availability`). Null when the page doesn't say.
     */
    fun availability(doc: Document, amazon: Boolean = isAmazon(doc)): Availability? =
        (if (amazon) amazonAvailability(doc) else null)
            ?: (if (isFlipkart(doc)) flipkartAvailability(doc) else null)
            ?: jsonLdAvailability(doc)
            ?: microdataAvailability(doc)
            ?: metaAvailability(doc)

    private fun amazonAvailability(doc: Document): Availability? {
        if (doc.selectFirst("#outOfStock, #outOfStockBuyBox_feature_div #outOfStock") != null) return Availability.OUT_OF_STOCK
        val text = doc.selectFirst("#availability")?.text()?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        return when {
            "currently unavailable" in text || "out of stock" in text || "unavailable" in text -> Availability.OUT_OF_STOCK
            "in stock" in text || "left in stock" in text || "available" in text -> Availability.IN_STOCK
            else -> null
        }
    }

    /** Flipkart's class names change constantly; its stock banners are matched by their exact text. */
    private fun flipkartAvailability(doc: Document): Availability? =
        if (doc.getElementsMatchingOwnText(FLIPKART_SOLD_OUT.toPattern()).isNotEmpty()) Availability.OUT_OF_STOCK else null

    private fun jsonLdAvailability(doc: Document): Availability? =
        doc.select("script[type=application/ld+json]").asSequence()
            .mapNotNull { runCatching { json.parseToJsonElement(it.data()) }.getOrNull() }
            .flatMap { products(it) }
            .mapNotNull { offerAvailability(it["offers"]) }
            .firstOrNull()

    /** One offer in stock makes the product available; all of them out of stock make it not. */
    private fun offerAvailability(element: JsonElement?): Availability? = when (element) {
        is JsonArray -> element.mapNotNull { offerAvailability(it) }.let { all ->
            when {
                Availability.IN_STOCK in all -> Availability.IN_STOCK
                all.isNotEmpty() -> Availability.OUT_OF_STOCK
                else -> null
            }
        }
        is JsonObject -> schemaAvailability(text(element["availability"])) ?: offerAvailability(element["offers"])
        else -> null
    }

    private fun microdataAvailability(doc: Document): Availability? =
        doc.selectFirst("[itemprop=availability]")?.let { schemaAvailability(it.attr("href").ifBlank { it.attr("content") }) }

    private fun metaAvailability(doc: Document): Availability? =
        schemaAvailability(metaAny(doc, "product:availability") ?: metaAny(doc, "og:availability"))

    /** A schema.org `ItemAvailability` (URL or bare name) or an Open Graph availability word. */
    private fun schemaAvailability(value: String?): Availability? {
        val v = value?.substringAfterLast('/')?.replace(" ", "")?.replace("_", "")?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        return when (v) {
            "instock", "onlineonly", "instoreonly", "limitedavailability", "preorder", "presale", "backorder",
            "availablefororder", "available" -> Availability.IN_STOCK
            "outofstock", "soldout", "discontinued", "oos", "unavailable", "pending" -> Availability.OUT_OF_STOCK
            else -> null
        }
    }

    private val FLIPKART_SOLD_OUT = Regex("""^\s*(Sold Out|Currently Unavailable|Coming Soon)\s*!?\s*$""", RegexOption.IGNORE_CASE)

    private fun isFlipkart(doc: Document): Boolean =
        runCatching { java.net.URI(doc.location()).host.orEmpty() }.getOrDefault("").let { it == "flipkart.com" || it.endsWith(".flipkart.com") }

    /** A price found on the page; [currency] is an ISO 4217 code when known. */
    private data class PagePrice(val amount: Double, val currency: String?)

    /** Open Graph / Facebook product tags. */
    private fun metaPrice(doc: Document): PagePrice? {
        val amount = listOf("product:price:amount", "og:price:amount")
            .firstNotNullOfOrNull { PriceParser.parseMachine(metaAny(doc, it)) } ?: return null
        val currency = listOf("product:price:currency", "og:price:currency").firstNotNullOfOrNull { metaAny(doc, it) }
        return PagePrice(amount, currency?.trim()?.uppercase())
    }

    private fun metaAny(doc: Document, key: String): String? =
        meta(doc, "meta[property=$key]") ?: meta(doc, "meta[name=$key]")

    /** JSON-LD `Product.offers`: Offer, list of offers, AggregateOffer or priceSpecification. */
    private fun jsonLdPrice(doc: Document): PagePrice? =
        doc.select("script[type=application/ld+json]").asSequence()
            .mapNotNull { runCatching { json.parseToJsonElement(it.data()) }.getOrNull() }
            .flatMap { products(it) }
            .mapNotNull { offerPrice(it["offers"]) }
            .firstOrNull()

    private fun offerPrice(element: JsonElement?): PagePrice? = when (element) {
        is JsonArray -> element.firstNotNullOfOrNull { offerPrice(it) }
        is JsonObject -> {
            val amount = PriceParser.parseMachine(text(element["price"]))
                ?: PriceParser.parseMachine(text(element["lowPrice"]))
                ?: (element["priceSpecification"]?.let { spec -> offerPrice(spec)?.amount })
            val currency = text(element["priceCurrency"])
                ?: (element["priceSpecification"]?.let { spec -> offerPrice(spec)?.currency })
            amount?.let { PagePrice(it, currency?.trim()?.uppercase()) }
                ?: offerPrice(element["offers"]) // AggregateOffer with nested offers
        }
        else -> null
    }

    private fun text(element: JsonElement?): String? = when (element) {
        is JsonPrimitive -> element.contentOrNull
        is JsonArray -> element.firstNotNullOfOrNull { text(it) }
        else -> null
    }

    /** Schema.org microdata: `itemprop="price"` with `content` or text. */
    private fun microdataPrice(doc: Document): PagePrice? {
        val node = doc.selectFirst("[itemprop=price]") ?: return null
        val amount = PriceParser.parseMachine(node.attr("content").ifBlank { null })
            ?: PriceParser.parseDisplay(node.text())
            ?: return null
        val currency = doc.selectFirst("[itemprop=priceCurrency]")
            ?.let { it.attr("content").ifBlank { it.text() } }?.trim()?.uppercase()?.takeIf { it.length == 3 }
            ?: PriceParser.currencyForSymbol(node.text())
        return PagePrice(amount, currency)
    }

    /**
     * Amazon's price-to-pay in the core price block (never the first price on the page, which can
     * be the M.R.P. or another product). The `a-offscreen` copy is sometimes empty, so the visible
     * whole/fraction parts and the accessibility label are fallbacks.
     */
    private fun amazonPrice(doc: Document): PagePrice? {
        val core = doc.select(
            "#corePriceDisplay_desktop_feature_div, #corePriceDisplay_mobile_feature_div, #corePrice_feature_div, " +
                "#corePrice_desktop, #corePrice_mobile_feature_div, #apex_desktop, #apex_mobile"
        )
        val scope = if (core.isEmpty()) doc.select("body") else core
        val toPay = scope.select(".priceToPay, .apexPriceToPay").firstOrNull()

        val text = toPay?.selectFirst(".a-offscreen")?.text()?.takeIf { it.isNotBlank() }
        val fromParts = toPay?.let { el ->
            val whole = el.selectFirst(".a-price-whole")?.text()?.filter { it.isDigit() }.orEmpty()
            val fraction = el.selectFirst(".a-price-fraction")?.text()?.filter { it.isDigit() }.orEmpty()
            if (whole.isEmpty()) null else if (fraction.isEmpty()) whole else "$whole.$fraction"
        }
        val label = doc.selectFirst("#apex-pricetopay-accessibility-label")?.text()
        val legacy = doc.selectFirst("#priceblock_dealprice, #priceblock_ourprice, #price_inside_buybox")?.text()

        val amount = PriceParser.parseDisplay(text)
            ?: fromParts?.toDoubleOrNull()
            ?: PriceParser.parseDisplay(label)
            ?: PriceParser.parseDisplay(legacy)
            ?: return null
        val symbol = toPay?.selectFirst(".a-price-symbol")?.text() ?: text ?: label ?: legacy
        return PagePrice(amount, PriceParser.currencyForSymbol(symbol) ?: amazonCurrency(doc))
    }

    /** Currency of an Amazon store from its domain. */
    private fun amazonCurrency(doc: Document): String? {
        val host = runCatching { java.net.URI(doc.location()).host.orEmpty() }.getOrDefault("")
            .removePrefix("www.").removePrefix("m.").removePrefix("smile.")
        return when (host.removePrefix("amazon.")) {
            "in" -> "INR"; "com" -> "USD"; "co.uk" -> "GBP"; "ca" -> "CAD"; "com.au" -> "AUD"
            "de", "fr", "it", "es", "nl", "ie", "com.be" -> "EUR"
            "co.jp" -> "JPY"; "ae" -> "AED"; "sg" -> "SGD"; "com.mx" -> "MXN"; "com.br" -> "BRL"
            "sa" -> "SAR"; "se" -> "SEK"; "pl" -> "PLN"; "com.tr" -> "TRY"; "eg" -> "EGP"
            else -> null
        }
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
