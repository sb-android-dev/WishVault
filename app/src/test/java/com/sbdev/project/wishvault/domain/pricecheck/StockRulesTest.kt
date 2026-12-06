package com.sbdev.project.wishvault.domain.pricecheck

import com.sbdev.project.wishvault.domain.model.StockStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StockRulesTest {

    private val day = StockRules.GONE_CONFIRM_MS

    @Test
    fun `a page with a price is in stock, a sold-out page out of stock`() {
        assertEquals(StockStatus.IN_STOCK to null, StockRules.next(StockStatus.OUT_OF_STOCK, null, StockSeen.AVAILABLE, 5))
        assertEquals("unknown stays unknown", null to null, StockRules.next(null, 3L, StockSeen.AVAILABLE, 5))
        assertEquals(StockStatus.OUT_OF_STOCK to null, StockRules.next(StockStatus.IN_STOCK, 1L, StockSeen.OUT_OF_STOCK, 5))
    }

    @Test
    fun `a dead link is believed only on a second read a day later`() {
        val first = StockRules.next(StockStatus.IN_STOCK, null, StockSeen.GONE, 1_000)
        assertEquals(StockStatus.IN_STOCK to 1_000L, first)
        assertEquals("too soon", first, StockRules.next(first.first, first.second, StockSeen.GONE, 1_000 + day - 1))
        assertEquals(StockStatus.GONE to 1_000L, StockRules.next(first.first, first.second, StockSeen.GONE, 1_000 + day))
    }

    @Test
    fun `any page that loads clears the doubt`() {
        assertEquals(StockStatus.IN_STOCK to null, StockRules.next(StockStatus.IN_STOCK, 1_000L, StockSeen.UNKNOWN, 2_000))
        assertEquals(null to null, StockRules.next(StockStatus.GONE, 1_000L, StockSeen.UNKNOWN, 2_000))
    }

    @Test
    fun `back in stock only from out of stock to available`() {
        assertTrue(StockRules.isBackInStock(StockStatus.OUT_OF_STOCK, StockSeen.AVAILABLE))
        assertFalse(StockRules.isBackInStock(null, StockSeen.AVAILABLE))
        assertFalse(StockRules.isBackInStock(StockStatus.IN_STOCK, StockSeen.AVAILABLE))
        assertFalse(StockRules.isBackInStock(StockStatus.OUT_OF_STOCK, StockSeen.UNKNOWN))
    }
}
