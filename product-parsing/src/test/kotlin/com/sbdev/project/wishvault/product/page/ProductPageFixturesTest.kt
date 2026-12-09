package com.sbdev.project.wishvault.product.page

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * Saved store pages (trimmed to the markup that matters, in `src/test/resources/pages`). When a
 * store changes its pages, save the new markup next to these and add a case: the parser is then
 * fixed against the real thing, and the old layouts keep working.
 */
class ProductPageFixturesTest {

    private data class Case(
        val file: String,
        val url: String,
        val title: String,
        val price: Double?,
        val currency: String?,
        val availability: Availability? = null,
    )

    private val cases = listOf(
        Case("amazon-in-stock.html", "https://www.amazon.in/dp/B09N3ZNHTY", "boAt Airdopes 141 Bluetooth TWS Earbuds", 1099.0, "INR", Availability.IN_STOCK),
        Case("amazon-deal.html", "https://www.amazon.in/dp/B0D812X9TB", "Samsung Galaxy M35 5G (Moonlight Blue, 8GB RAM, 128GB Storage)", 15499.0, "INR"),
        Case("flipkart-in-stock.html", "https://www.flipkart.com/hrx/p/itmcb3376dd91ea7", "HRX Solid Men Blue Track Pants", 599.0, "INR", Availability.IN_STOCK),
        Case("shopify-json-ld.html", "https://goods.example.com/products/classic-wallet", "Classic Leather Wallet", 49.0, "USD", Availability.IN_STOCK),
        // Out of stock: the stale price on the page is not taken.
        Case("amazon-out-of-stock.html", "https://www.amazon.in/dp/B0863TXGM3", "Sony WH-1000XM4 Wireless Noise Cancelling Headphones", null, null, Availability.OUT_OF_STOCK),
        // No featured offer: no price, not the sponsored product's nor the lowest other offer.
        Case("amazon-no-featured-offer.html", "https://www.amazon.in/dp/B0DB269JKH", "Portronics Clamp M4 Car Smartphones Holder Stand", null, null, null),
        Case("flipkart-sold-out.html", "https://www.flipkart.com/apple-iphone-13/p/itm6c601e0a58b3c", "Apple iPhone 13 (Midnight, 128 GB)", null, null, Availability.OUT_OF_STOCK),
        Case("meta-tags-only.html", "https://shop.example.de/kaffeemuehle-classic", "Kaffeemühle Classic", 89.9, "EUR"),
    )

    private fun parse(case: Case): LinkPreview {
        val html = javaClass.getResource("/pages/${case.file}")?.readText() ?: error("Missing fixture ${case.file}")
        val preview = ProductPageParser.parse(Jsoup.parse(html, case.url))
        assertNotNull("${case.file} parsed as a bot check", preview)
        return preview!!
    }

    @Test
    fun `every saved page gives its title, price, currency and availability`() {
        cases.forEach { case ->
            val preview = parse(case)
            assertEquals(case.file, case.title, preview.title)
            assertEquals(case.file, case.price, preview.price)
            assertEquals(case.file, case.currency, preview.currency)
            assertEquals(case.file, case.availability, preview.availability)
        }
    }
}
