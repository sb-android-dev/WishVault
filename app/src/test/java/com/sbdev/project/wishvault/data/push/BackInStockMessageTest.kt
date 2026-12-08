package com.sbdev.project.wishvault.data.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackInStockMessageTest {

    private val valid = mapOf("type" to "back_in_stock", "uid" to "u1", "itemId" to "i-1", "checkedAt" to "1700000000000")

    @Test
    fun `parses a back-in-stock message`() {
        assertEquals(BackInStockMessage("u1", "i-1", 1_700_000_000_000L), BackInStockMessage.from(valid))
    }

    @Test
    fun `other or malformed messages are ignored`() {
        assertNull(BackInStockMessage.from(valid + ("type" to "price_drop")))
        assertNull(BackInStockMessage.from(valid - "uid"))
        assertNull(BackInStockMessage.from(valid + ("itemId" to " ")))
        assertNull(BackInStockMessage.from(valid + ("checkedAt" to "soon")))
    }
}
