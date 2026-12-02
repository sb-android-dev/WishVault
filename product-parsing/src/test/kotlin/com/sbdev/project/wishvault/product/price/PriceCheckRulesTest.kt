package com.sbdev.project.wishvault.product.price

import org.junit.Assert.assertEquals
import org.junit.Test

class PriceCheckRulesTest {

    @Test
    fun `rules classify changes to the cent`() {
        assertEquals(PriceChange.DROPPED, PriceCheckRules.evaluate(599.0, 549.0))
        assertEquals(PriceChange.INCREASED, PriceCheckRules.evaluate(599.0, 649.0))
        assertEquals(PriceChange.UNCHANGED, PriceCheckRules.evaluate(599.0, 599.001))
        assertEquals(PriceChange.NOT_FOUND, PriceCheckRules.evaluate(599.0, null))
    }

    @Test
    fun `page prices count only in the item's currency or without one`() {
        assertEquals(true, PriceCheckRules.accepts(PagePrice(10.0, "INR"), "INR"))
        assertEquals(true, PriceCheckRules.accepts(PagePrice(10.0, null), "INR"))
        assertEquals(true, PriceCheckRules.accepts(PagePrice(10.0, "inr"), "INR"))
        assertEquals(false, PriceCheckRules.accepts(PagePrice(10.0, "USD"), "INR"))
    }
}
