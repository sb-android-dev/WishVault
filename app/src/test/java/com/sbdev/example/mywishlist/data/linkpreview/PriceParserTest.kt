package com.sbdev.example.mywishlist.data.linkpreview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PriceParserTest {

    @Test
    fun `machine values`() {
        assertEquals(453.0, PriceParser.parseMachine("453")!!, 0.0)
        assertEquals(599.0, PriceParser.parseMachine(" 599.00 ")!!, 0.0)
        assertEquals(1299.5, PriceParser.parseMachine("1,299.50")!!, 0.0)
        assertNull(PriceParser.parseMachine("free"))
        assertNull(PriceParser.parseMachine("0"))
        assertNull(PriceParser.parseMachine("-5"))
        assertNull(PriceParser.parseMachine(null))
    }

    @Test
    fun `display text in common formats`() {
        assertEquals(599.0, PriceParser.parseDisplay("₹599.00")!!, 0.0)
        assertEquals(1499.0, PriceParser.parseDisplay("M.R.P: ₹1,499.00")!!, 0.0)
        assertEquals(150000.0, PriceParser.parseDisplay("₹1,50,000")!!, 0.0)
        assertEquals(12.99, PriceParser.parseDisplay("$12.99")!!, 0.0)
        assertEquals(1299.0, PriceParser.parseDisplay("1.299,00 €")!!, 0.0)
        assertEquals(1299.0, PriceParser.parseDisplay("1.299 €")!!, 0.0)
        assertEquals(12.5, PriceParser.parseDisplay("12,50 €")!!, 0.0)
        assertEquals(1234567.0, PriceParser.parseDisplay("1 234 567 kr")!!, 0.0)
        assertEquals(599.0, PriceParser.parseDisplay("₹599.00 with 40 percent savings")!!, 0.0)
        assertNull(PriceParser.parseDisplay("Currently unavailable"))
        assertNull(PriceParser.parseDisplay(" "))
    }

    @Test
    fun `currency from unambiguous symbols only`() {
        assertEquals("INR", PriceParser.currencyForSymbol("₹599"))
        assertEquals("INR", PriceParser.currencyForSymbol("Rs. 599"))
        assertEquals("EUR", PriceParser.currencyForSymbol("12,50 €"))
        assertEquals("GBP", PriceParser.currencyForSymbol("£10"))
        assertNull(PriceParser.currencyForSymbol("$12.99"))
        assertNull(PriceParser.currencyForSymbol(null))
    }
}
