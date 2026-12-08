package com.sbdev.project.wishvault.product.page

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Synthetic pages reproducing the markup patterns of real shop pages. */
class ProductPageParserTest {

    private fun parse(html: String, url: String) = ProductPageParser.parse(Jsoup.parse(html, url))

    @Test
    fun `open graph page`() {
        val preview = parse(
            """
            <html><head><title>Track Pants | Flipkart.com</title>
            <meta property="og:title" content="HRX Solid Men Blue Track Pants">
            <meta property="og:image" content="https://rukminim2.flixcart.com/image/300/300/pants.jpeg">
            <meta property="og:site_name" content="Flipkart.com">
            <link rel="icon" href="/favicon.ico"></head><body></body></html>
            """,
            "https://www.flipkart.com/hrx/p/itmcb3376dd91ea7",
        )!!
        assertEquals("HRX Solid Men Blue Track Pants", preview.title)
        assertEquals("https://rukminim2.flixcart.com/image/300/300/pants.jpeg", preview.imageUrl)
        assertEquals("Flipkart.com", preview.siteName)
    }

    @Test
    fun `relative og image is made absolute and favicon is never used`() {
        val withRelative = parse(
            """<html><head><meta property="og:image" content="/img/p.png"></head></html>""",
            "https://shop.example.com/p/1",
        )!!
        assertEquals("https://shop.example.com/img/p.png", withRelative.imageUrl)

        val onlyFavicon = parse(
            """<html><head><title>Thing</title><link rel="icon" href="/favicon.ico"></head></html>""",
            "https://shop.example.com/p/1",
        )!!
        assertEquals("", onlyFavicon.imageUrl)
        assertEquals("Thing", onlyFavicon.title)
    }

    @Test
    fun `twitter card and image_src fallbacks`() {
        assertEquals(
            "https://cdn.example.com/t.jpg",
            parse("""<html><head><meta name="twitter:image" content="https://cdn.example.com/t.jpg"></head></html>""", "https://example.com/")!!.imageUrl,
        )
        assertEquals(
            "https://cdn.example.com/s.jpg",
            parse("""<html><head><link rel="image_src" href="https://cdn.example.com/s.jpg"></head></html>""", "https://example.com/")!!.imageUrl,
        )
    }

    @Test
    fun `json-ld product image in graph, array and ImageObject forms`() {
        val graph = """
            <html><head><script type="application/ld+json">
            {"@context":"https://schema.org","@graph":[{"@type":"WebPage"},
             {"@type":"Product","name":"Lamp","image":["https://cdn.example.com/lamp-1.jpg","https://cdn.example.com/lamp-2.jpg"]}]}
            </script></head></html>"""
        assertEquals("https://cdn.example.com/lamp-1.jpg", parse(graph, "https://example.com/lamp")!!.imageUrl)

        val imageObject = """
            <html><head><script type="application/ld+json">
            [{"@type":["Product","Thing"],"image":{"@type":"ImageObject","url":"/media/chair.webp"}}]
            </script></head></html>"""
        assertEquals("https://example.com/media/chair.webp", parse(imageObject, "https://example.com/chair")!!.imageUrl)

        val broken = """<html><head><script type="application/ld+json">{not json</script></head></html>"""
        assertEquals("", parse(broken, "https://example.com/x")!!.imageUrl)
    }

    @Test
    fun `amazon desktop landing image prefers hi-res then largest dynamic image`() {
        val hires = """
            <html><head><title>Ambrane Converter : Amazon.in: Electronics</title></head><body>
            <span id="productTitle">  Ambrane 2-in-1 Type C to 3.5mm Converter  </span>
            <img id="landingImage" src="https://m.media-amazon.com/images/I/71v._SX300_.jpg"
                 data-old-hires="https://m.media-amazon.com/images/I/71v._SL1500_.jpg">
            </body></html>"""
        val preview = parse(hires, "https://www.amazon.in/dp/B0DK1HNNKH")!!
        assertEquals("Ambrane 2-in-1 Type C to 3.5mm Converter", preview.title)
        assertEquals("https://m.media-amazon.com/images/I/71v._SL1500_.jpg", preview.imageUrl)

        val dynamic = """
            <html><body><img id="landingImage" src="https://m.media-amazon.com/images/I/a._SX300_.jpg"
             data-old-hires=""
             data-a-dynamic-image='{"https://m.media-amazon.com/images/I/a._SX355_.jpg":[355,355],"https://m.media-amazon.com/images/I/a._SX679_.jpg":[679,679],"https://m.media-amazon.com/images/I/a._SX466_.jpg":[466,466]}'>
            </body></html>"""
        assertEquals("https://m.media-amazon.com/images/I/a._SX679_.jpg", parse(dynamic, "https://www.amazon.in/dp/B000000000")!!.imageUrl)
    }

    @Test
    fun `amazon mobile main image uses data-a-hires`() {
        val html = """
            <html><head><title>Ambrane 2-in-1 Converter</title></head><body>
            <img src="https://m.media-amazon.com/images/I/other._AC_UC200,200_.jpg">
            <img alt="Ambrane" id="main-image" src="https://m.media-amazon.com/images/I/71v._AC_UF350,350_QL50_.jpg"
                 data-a-hires="https://m.media-amazon.com/images/I/71v._AC_UF1000,1000_QL80_.jpg">
            </body></html>"""
        val preview = parse(html, "https://www.amazon.in/dp/B0DK1HNNKH")!!
        assertEquals("https://m.media-amazon.com/images/I/71v._AC_UF1000,1000_QL80_.jpg", preview.imageUrl)
        assertEquals("Ambrane 2-in-1 Converter", preview.title)
    }

    @Test
    fun `amazon markup is ignored on other sites`() {
        val html = """<html><body><img id="main-image" data-a-hires="https://cdn.example.com/x.jpg"></body></html>"""
        assertEquals("", parse(html, "https://example.com/p")!!.imageUrl)
    }

    @Test
    fun `price from open graph product tags`() {
        val preview = parse(
            """<html><head>
            <meta property="product:price:amount" content="1299.00">
            <meta property="product:price:currency" content="inr"></head></html>""",
            "https://shop.example.com/p/1",
        )!!
        assertEquals(1299.0, preview.price!!, 0.0)
        assertEquals("INR", preview.currency)
    }

    @Test
    fun `price from json-ld offers in its different shapes`() {
        fun ldPrice(offers: String) = parse(
            """<html><head><script type="application/ld+json">{"@type":"Product","name":"X","offers":$offers}</script></head></html>""",
            "https://shop.example.com/p/1",
        )!!.let { it.price to it.currency }

        // Flipkart's real shape
        assertEquals(453.0 to "INR", ldPrice("""{"price":453,"priceCurrency":"INR","availability":"https://schema.org/InStock"}"""))
        assertEquals(19.99 to "USD", ldPrice("""[{"@type":"Offer","price":"19.99","priceCurrency":"USD"}]"""))
        assertEquals(10.0 to "EUR", ldPrice("""{"@type":"AggregateOffer","lowPrice":"10","highPrice":"20","priceCurrency":"EUR"}"""))
        assertEquals(75.0 to "GBP", ldPrice("""{"@type":"Offer","priceSpecification":{"price":"75.00","priceCurrency":"GBP"}}"""))
        assertEquals(null to null, ldPrice("""{"@type":"Offer","availability":"OutOfStock"}"""))
    }

    @Test
    fun `price from microdata`() {
        val preview = parse(
            """<html><body><div itemscope itemtype="https://schema.org/Product">
            <span itemprop="price" content="249.50">₹249.50</span><meta itemprop="priceCurrency" content="INR">
            </div></body></html>""",
            "https://shop.example.com/p/1",
        )!!
        assertEquals(249.5, preview.price!!, 0.0)
        assertEquals("INR", preview.currency)
    }

    @Test
    fun `amazon price to pay with empty offscreen text uses the visible parts, not MRP`() {
        // Mirrors the real page: an unrelated price and the M.R.P. appear before price-to-pay.
        val html = """
            <html><body>
            <span class="a-price"><span class="a-offscreen">₹999</span></span>
            <div id="corePriceDisplay_mobile_feature_div">
              <span id="apex-pricetopay-accessibility-label" class="aok-offscreen"> ₹599.00 with 40 percent savings </span>
              <span class="a-price priceToPay apex-pricetopay-value"><span class="a-offscreen"> </span>
                <span aria-hidden="true"><span class="a-price-symbol">₹</span><span class="a-price-whole">599</span></span></span>
              <span class="a-price a-text-price"><span class="a-offscreen">M.R.P: ₹1,499.00</span></span>
            </div></body></html>"""
        val preview = parse(html, "https://www.amazon.in/dp/B0DK1HNNKH")!!
        assertEquals(599.0, preview.price!!, 0.0)
        assertEquals("INR", preview.currency)
    }

    @Test
    fun `amazon price with fraction and currency from the store domain`() {
        val html = """
            <html><body><div id="corePrice_feature_div">
              <span class="a-price priceToPay"><span class="a-offscreen"></span>
                <span class="a-price-symbol">$</span><span class="a-price-whole">24<span class="a-price-decimal">.</span></span><span class="a-price-fraction">99</span></span>
            </div></body></html>"""
        val preview = parse(html, "https://www.amazon.com/dp/B000000000")!!
        assertEquals(24.99, preview.price!!, 0.0)
        assertEquals("USD", preview.currency)
    }

    @Test
    fun `amazon price from the offscreen copy when present`() {
        val html = """
            <html><body><div id="corePriceDisplay_desktop_feature_div">
              <span class="a-price priceToPay"><span class="a-offscreen">₹1,299.00</span></span>
            </div></body></html>"""
        assertEquals(1299.0, parse(html, "https://www.amazon.in/dp/B000000000")!!.price!!, 0.0)
    }

    @Test
    fun `pages without a price leave it empty`() {
        val preview = parse("""<html><head><title>Blog post</title></head></html>""", "https://example.com/post")!!
        assertNull(preview.price)
        assertNull(preview.currency)
    }

    @Test
    fun `bot check pages are treated as a failed fetch`() {
        val captcha = """
            <html><head><title>Amazon.in</title></head><body>
            <form method="get" action="/errors/validateCaptcha"><input id="captchacharacters"></form>
            </body></html>"""
        assertNull(parse(captcha, "https://www.amazon.in/dp/B0DK1HNNKH"))

        val supportNotice = """<html><body>To discuss automated access to Amazon data please contact api-services-support@amazon.com.</body></html>"""
        assertNull(parse(supportNotice, "https://www.amazon.in/dp/B0DK1HNNKH"))
    }

    @Test
    fun `availability from schema dot org, microdata and open graph`() {
        fun availability(head: String, body: String = "") =
            parse("<html><head>$head</head><body>$body</body></html>", "https://shop.example.com/p/1")!!.availability

        fun jsonLd(offers: String) = """<script type="application/ld+json">{"@type":"Product","offers":$offers}</script>"""

        assertEquals(Availability.IN_STOCK, availability(jsonLd("""{"price":"10","availability":"https://schema.org/InStock"}""")))
        assertEquals(Availability.IN_STOCK, availability(jsonLd("""{"price":"10","availability":"PreOrder"}""")))
        assertEquals(Availability.OUT_OF_STOCK, availability(jsonLd("""{"price":"10","availability":"http://schema.org/SoldOut"}""")))
        assertEquals(Availability.OUT_OF_STOCK, availability(jsonLd("""{"availability":"https://schema.org/Discontinued"}""")))
        // Variants: one in stock is enough.
        assertEquals(Availability.IN_STOCK, availability(jsonLd("""[{"availability":"OutOfStock"},{"availability":"InStock"}]""")))
        assertEquals(Availability.OUT_OF_STOCK, availability(jsonLd("""[{"availability":"OutOfStock"},{"availability":"OutOfStock"}]""")))

        assertEquals(Availability.OUT_OF_STOCK, availability("", """<link itemprop="availability" href="https://schema.org/OutOfStock">"""))
        assertEquals(Availability.IN_STOCK, availability("""<meta property="product:availability" content="in stock">"""))
        assertEquals(Availability.OUT_OF_STOCK, availability("""<meta property="og:availability" content="oos">"""))
        assertNull(availability("""<meta property="og:title" content="Thing">"""))
    }

    @Test
    fun `an out-of-stock page gives no price, even with one in its markup`() {
        val preview = parse(
            """<html><head><meta property="product:price:amount" content="499">
               <meta property="product:availability" content="out of stock"></head></html>""",
            "https://shop.example.com/p/1",
        )!!
        assertEquals(Availability.OUT_OF_STOCK, preview.availability)
        assertNull(preview.price)
    }

    @Test
    fun `a sold out label elsewhere than flipkart is not a stock signal`() {
        val preview = parse(
            """<html><head><meta property="product:price:amount" content="499"></head><body><div>Sold Out</div></body></html>""",
            "https://shop.example.com/p/1",
        )!!
        assertNull(preview.availability)
        assertEquals(499.0, preview.price)
    }
}
