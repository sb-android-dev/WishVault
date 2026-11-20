package com.sbdev.example.mywishlist.core

import com.sbdev.example.mywishlist.data.backup.FileBackupRepository
import com.sbdev.example.mywishlist.domain.model.Wishlist
import com.sbdev.example.mywishlist.item
import com.sbdev.example.mywishlist.ui.home.HomeViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class FormattingTest {

    @Test
    fun `parse money input`() {
        assertEquals(1299.5, Money.parse("1,299.50")!!, 0.0)
        assertEquals(0.0, Money.parse("0")!!, 0.0)
        assertNull(Money.parse(""))
        assertNull(Money.parse("abc"))
        assertNull(Money.parse("-5"))
        assertNull(Money.parse("1.2.3"))
    }

    @Test
    fun `money input round trip drops trailing zero`() {
        assertEquals("1500", Money.toInput(1500.0))
        assertEquals("12.5", Money.toInput(12.5))
        assertEquals("", Money.toInput(null))
    }

    @Test
    fun `format rupees with symbol and no zero paise`() {
        // Grouping differs by platform: Android (ICU) prints ₹1,50,000, the desktop JDK ₹150,000.
        val text = Money.format(150000.0, "INR")
        assertEquals(true, text.startsWith("₹"))
        assertEquals("150000", text.filter { it.isDigit() })
        assertEquals("₹12.50", Money.format(12.5, "INR"))
        assertEquals("$12.50", Money.format(12.5, "USD", Locale.US))
    }

    @Test
    fun `extract url from shared text`() {
        assertEquals(
            "https://www.amazon.in/dp/B0ABC",
            Links.extractUrl("Check out this deal! https://www.amazon.in/dp/B0ABC."),
        )
        assertEquals("http://x.io/a?b=1", Links.extractUrl("http://x.io/a?b=1"))
        assertNull(Links.extractUrl("no link here"))
        assertNull(Links.extractUrl(null))
    }

    @Test
    fun `extract title prefers subject then text without url`() {
        assertEquals("Cool Phone", Links.extractTitle("https://a.com", "Cool Phone"))
        assertEquals("Sony WH-1000XM5", Links.extractTitle("Sony WH-1000XM5 https://a.com/p", null))
        assertNull(Links.extractTitle("https://a.com/p", null))
    }

    @Test
    fun `clean title strips trailing site names only`() {
        assertEquals("Nintendo Switch 2", Links.cleanTitle("Nintendo Switch 2 - Wikipedia", "Wikipedia"))
        assertEquals("Sony WH-1000XM5 Headphones", Links.cleanTitle("Sony WH-1000XM5 Headphones | Flipkart.com"))
        assertEquals("Kindle Paperwhite", Links.cleanTitle("Kindle Paperwhite : Amazon.in"))
        // Hyphenated product names and short titles are left alone.
        assertEquals("Wi-Fi Router", Links.cleanTitle("Wi-Fi Router"))
        assertEquals("Spider-Man - Miles Morales", Links.cleanTitle("Spider-Man - Miles Morales"))
    }

    @Test
    fun `normalize adds scheme`() {
        assertEquals("https://flipkart.com/x", Links.normalize(" flipkart.com/x "))
        assertEquals("http://a.com", Links.normalize("http://a.com"))
        assertEquals("flipkart.com", Links.host("https://www.flipkart.com/item/1"))
    }

    @Test
    fun `csv escaping`() {
        assertEquals("plain", FileBackupRepository.csvEscape("plain"))
        assertEquals("\"a,b\"", FileBackupRepository.csvEscape("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", FileBackupRepository.csvEscape("say \"hi\""))
    }

    @Test
    fun `color helpers`() {
        assertEquals(0xFFF288AB.toInt(), ColorUtils.parse("#f288ab"))
        assertEquals(0xFFFFFFFF.toInt(), ColorUtils.surfaceFor(0xFF000000.toInt(), 1f))
    }

    @Test
    fun `share text lists pending items by priority with total`() {
        val list = Wishlist(id = 1, name = "Birthday", emoji = "🎂")
        val text = HomeViewModel.buildShareText(
            list,
            listOf(
                item(1, name = "Book", price = 20.0),
                item(2, name = "Bike", price = 300.0, priority = com.sbdev.example.mywishlist.domain.model.Priority.HIGH),
                item(3, name = "Old thing", purchased = true),
            ),
            "USD",
        )
        val lines = text.lines()
        assertEquals("🎂 Birthday", lines[0])
        assertEquals(true, lines[2].startsWith("• Bike"))
        assertEquals(true, lines[3].startsWith("• Book"))
        assertEquals(false, text.contains("Old thing"))
        assertEquals(true, lines.last().startsWith("Total:"))
    }
}
