package com.sbdev.example.mywishlist.domain

import com.sbdev.example.mywishlist.item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PriceDropTest {

    private val dropped = item(1, price = 407.0).copy(previousPrice = 453.0, hasUnreadDrop = true)

    @Test
    fun `drop amount and percent`() {
        assertEquals(46.0, dropped.priceDrop!!, 0.001)
        assertEquals(10, dropped.priceDropPercent)
        // A tiny drop still shows as at least 1%.
        assertEquals(1, item(2, price = 999.0).copy(previousPrice = 1000.0).priceDropPercent)
    }

    @Test
    fun `no drop without a lower previous price`() {
        assertNull(item(1, price = 453.0).priceDrop)
        assertNull(item(1, price = 453.0).copy(previousPrice = 440.0).priceDrop) // price rose
        assertNull(item(1, price = 453.0).copy(previousPrice = 453.0).priceDropPercent)
    }

    @Test
    fun `alert is active only for unread, undismissed drops on items still wanted`() {
        assertEquals(true, dropped.hasActiveDropAlert)
        assertEquals(false, dropped.copy(isAlertDismissed = true).hasActiveDropAlert)
        assertEquals(false, dropped.copy(hasUnreadDrop = false).hasActiveDropAlert)
        assertEquals(false, dropped.copy(isPurchased = true).hasActiveDropAlert)
        assertEquals(false, dropped.copy(previousPrice = 400.0).hasActiveDropAlert) // stale flag after a rise
    }
}
