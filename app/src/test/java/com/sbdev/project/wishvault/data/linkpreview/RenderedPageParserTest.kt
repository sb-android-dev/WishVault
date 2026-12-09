package com.sbdev.project.wishvault.data.linkpreview

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderedPageParserTest {

    /** What `evaluateJavascript` returns for a script that returns [json]: the string, JSON-quoted. */
    private fun jsValue(json: String) = Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(json))

    private fun fields(price: String = "", title: String = "", image: String = "", blocked: Boolean = false, url: String = URL) =
        RenderedPageFields(url = url, title = title, image = image, price = price, blocked = blocked)

    @Test
    fun `decodes the script result`() {
        val raw = jsValue("""{"url":"$URL","title":" HRX Track Pants ","image":"https://img/p.jpg","price":"₹407","blocked":false}""")
        val f = RenderedPageParser.parseFields(raw)!!
        assertEquals("HRX Track Pants", f.title)
        assertEquals("₹407", f.price)
        assertEquals("https://img/p.jpg", f.image)
        assertFalse(f.blocked)
    }

    @Test
    fun `null or garbage results are ignored`() {
        assertNull(RenderedPageParser.parseFields(null))
        assertNull(RenderedPageParser.parseFields("null"))
        assertNull(RenderedPageParser.parseFields(jsValue("not json")))
    }

    @Test
    fun `on-screen price fills in when the page has no structured price`() {
        val html = """<html><head><title>Buy HRX Track Pants Online</title>
            <meta property="og:image" content="https://rukminim2.flixcart.com/p.jpeg"></head><body></body></html>"""
        val preview = RenderedPageParser.toPreview(fields(price = "₹1,899", title = "HRX Track Pants"), html)!!
        assertEquals("HRX Track Pants", preview.title) // the page's h1, not the <title> SEO text
        assertEquals("https://rukminim2.flixcart.com/p.jpeg", preview.imageUrl)
        assertEquals(1899.0, preview.price!!, 0.0)
        assertEquals("INR", preview.currency)
    }

    @Test
    fun `structured price wins over the on-screen one`() {
        val html = """<html><head><title>Lamp</title>
            <script type="application/ld+json">{"@type":"Product","offers":{"price":"799","priceCurrency":"INR"}}</script>
            </head></html>"""
        val preview = RenderedPageParser.toPreview(fields(price = "₹999"), html)!!
        assertEquals(799.0, preview.price!!, 0.0)
        assertEquals("Lamp", preview.title)
    }

    @Test
    fun `bot check pages give nothing`() {
        assertNull(RenderedPageParser.toPreview(fields(price = "₹10", blocked = true), "<html></html>"))
        val captcha = """<html><body><form action="/errors/validateCaptcha"></form></body></html>"""
        assertNull(RenderedPageParser.toPreview(fields(price = "₹10", url = "https://www.amazon.in/dp/X"), captcha))
    }

    @Test
    fun `works from the script fields alone when the html is unavailable`() {
        val preview = RenderedPageParser.toPreview(fields(price = "₹599", title = "Converter", image = "https://m.media-amazon.com/a.jpg"), null)!!
        assertEquals("Converter", preview.title)
        assertEquals(599.0, preview.price!!, 0.0)
        assertTrue(preview.imageUrl.startsWith("https://"))
    }

    @Test
    fun `an empty page gives nothing`() {
        assertNull(RenderedPageParser.toPreview(fields(), null))
    }

    private companion object {
        const val URL = "https://www.flipkart.com/hrx-track-pants/p/itm123"
    }

    @Test
    fun `a settled page without a price gives none`() {
        // Amazon without a featured offer: the buy box rendered, with no price to pay.
        val raw = jsValue("""{"url":"$URL","title":"Car holder","image":"","price":"","blocked":false,"unavailable":false,"settled":true}""")
        val fields = RenderedPageParser.parseFields(raw)!!
        assertTrue(fields.settled)
        assertNull(RenderedPageParser.toPreview(fields, null)?.price)
    }

    @Test
    fun `an unavailable page gives no price, whatever is still on screen`() {
        val raw = jsValue("""{"url":"$URL","title":"iPhone 13","image":"","price":"","blocked":false,"unavailable":true}""")
        assertTrue(RenderedPageParser.parseFields(raw)!!.unavailable)

        val html = """<html><head><script type="application/ld+json">{"@type":"Product","offers":{"price":"49999","priceCurrency":"INR"}}</script></head></html>"""
        val preview = RenderedPageParser.toPreview(fields(price = "₹49,999", title = "iPhone 13").copy(unavailable = true), html)!!
        assertEquals(com.sbdev.project.wishvault.product.page.Availability.OUT_OF_STOCK, preview.availability)
        assertNull(preview.price)
        assertEquals("iPhone 13", preview.title)
    }
}
