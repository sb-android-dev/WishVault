package com.sbdev.example.mywishlist.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

class PriceBackfillTest {

    @Test
    fun `no history uses current price and no previous`() {
        assertEquals(500.0 to null, priceBackfill(emptyList(), 500.0))
    }

    @Test
    fun `single entry means the price never changed`() {
        assertEquals(500.0 to null, priceBackfill(listOf(500.0), 500.0))
    }

    @Test
    fun `previous is the last price that differs from the current one`() {
        assertEquals(500.0 to 450.0, priceBackfill(listOf(500.0, 450.0, 400.0), 400.0))
        // Price went back up to an earlier value: previous is the dip, initial stays the first entry.
        assertEquals(100.0 to 80.0, priceBackfill(listOf(100.0, 80.0, 100.0), 100.0))
    }
}
