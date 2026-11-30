package com.sbdev.project.wishvault.data.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PriceDropMessageTest {

    private val valid = mapOf(
        "type" to "price_drop",
        "uid" to "uid-1",
        "itemId" to "0b6c1d8e-1111-2222-3333-444455556666",
        "newPrice" to "899.00",
        "oldPrice" to "999.50",
        "currency" to "INR",
        "checkedAt" to "1764500000000",
    )

    @Test
    fun `parses a price drop`() {
        assertEquals(
            PriceDropMessage("uid-1", "0b6c1d8e-1111-2222-3333-444455556666", 899.0, 999.5, "INR", 1_764_500_000_000),
            PriceDropMessage.from(valid),
        )
    }

    @Test
    fun `old price and currency are optional`() {
        val message = PriceDropMessage.from(valid - "oldPrice" - "currency")!!
        assertNull(message.oldPrice)
        assertNull(message.currency)
    }

    @Test
    fun `other or malformed messages are ignored`() {
        assertNull(PriceDropMessage.from(valid + ("type" to "something_else")))
        assertNull(PriceDropMessage.from(valid - "type"))
        assertNull(PriceDropMessage.from(valid - "uid"))
        assertNull(PriceDropMessage.from(valid - "itemId"))
        assertNull(PriceDropMessage.from(valid + ("newPrice" to "cheap")))
        assertNull(PriceDropMessage.from(valid + ("newPrice" to "-1")))
        assertNull(PriceDropMessage.from(valid + ("newPrice" to "NaN")))
        assertNull(PriceDropMessage.from(valid - "checkedAt"))
        assertNull(PriceDropMessage.from(emptyMap()))
    }

    @Test
    fun `a bad old price is dropped rather than failing the message`() {
        assertNull(PriceDropMessage.from(valid + ("oldPrice" to "n/a"))!!.oldPrice)
    }
}
