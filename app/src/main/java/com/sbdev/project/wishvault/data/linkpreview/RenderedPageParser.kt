package com.sbdev.project.wishvault.data.linkpreview

import com.sbdev.project.wishvault.product.page.Availability
import com.sbdev.project.wishvault.product.page.LinkPreview
import com.sbdev.project.wishvault.product.page.PriceParser
import com.sbdev.project.wishvault.product.page.ProductPageParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.jsoup.Jsoup

/** What `assets/product_extract.js` read from the rendered page. */
data class RenderedPageFields(
    val url: String,
    val title: String,
    val image: String,
    /** Display text such as "₹1,899"; empty when no price was found yet. */
    val price: String,
    /** The page is a bot check / captcha, not the product. */
    val blocked: Boolean,
    /** The page says the product can't be bought now (sold out, unavailable). */
    val unavailable: Boolean = false,
    /** The shop's own price block has rendered: no [price] by now means the page has none. */
    val settled: Boolean = false,
)

/**
 * Turns what the Tier 2 WebView extractor read into a [LinkPreview]. Pure (no Android) so it is
 * unit-testable.
 */
object RenderedPageParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** `evaluateJavascript` hands back the script's value JSON-encoded; a string comes back quoted. */
    fun decodeJsString(raw: String?): String? =
        raw?.takeIf { it != "null" }?.let { runCatching { json.decodeFromString<String>(it) }.getOrNull() }

    fun parseFields(raw: String?): RenderedPageFields? {
        val obj = decodeJsString(raw)
            ?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
            ?: return null
        fun field(key: String) = (obj[key] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        return RenderedPageFields(
            url = field("url"),
            title = field("title"),
            image = field("image"),
            price = field("price"),
            blocked = field("blocked") == "true",
            unavailable = field("unavailable") == "true",
            settled = field("settled") == "true",
        )
    }

    /**
     * Combines the script's fields with the rendered HTML. The HTML goes through the same
     * [ProductPageParser] as Tier 1, so structured data (JSON-LD, Open Graph) wins for the price;
     * the script's on-screen price fills in when the page has none. Null for a bot-check page or
     * when nothing useful was found.
     */
    fun toPreview(fields: RenderedPageFields, html: String?): LinkPreview? {
        if (fields.blocked) return null
        val parsed = html?.let { ProductPageParser.parse(Jsoup.parse(it, fields.url)) }
        if (html != null && parsed == null) return null // the rendered page was a bot check

        val availability = if (fields.unavailable) Availability.OUT_OF_STOCK else parsed?.availability
        if (availability == Availability.OUT_OF_STOCK) {
            // Whatever price is still on screen is stale.
            return LinkPreview(
                title = fields.title.ifBlank { parsed?.title.orEmpty() },
                imageUrl = parsed?.imageUrl?.takeIf { it.startsWith("http") } ?: fields.image.takeIf { it.startsWith("http") }.orEmpty(),
                siteName = parsed?.siteName.orEmpty(),
                description = parsed?.description.orEmpty(),
                availability = availability,
            )
        }
        val shownPrice = PriceParser.parseDisplay(fields.price)
        val price = parsed?.price ?: shownPrice
        val currency = if (parsed?.price != null) parsed.currency
        else PriceParser.currencyForSymbol(fields.price) ?: parsed?.currency

        val title = fields.title.ifBlank { parsed?.title.orEmpty() }
        val image = parsed?.imageUrl?.takeIf { it.startsWith("http") } ?: fields.image.takeIf { it.startsWith("http") }.orEmpty()
        if (title.isBlank() && image.isBlank() && price == null) return null

        return LinkPreview(
            title = title,
            imageUrl = image,
            siteName = parsed?.siteName.orEmpty(),
            description = parsed?.description.orEmpty(),
            price = price,
            currency = currency,
            availability = availability,
        )
    }
}
