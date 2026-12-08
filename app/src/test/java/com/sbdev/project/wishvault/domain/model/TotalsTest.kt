package com.sbdev.project.wishvault.domain.model

import com.sbdev.project.wishvault.item
import org.junit.Assert.assertEquals
import org.junit.Test

class TotalsTest {

    @Test
    fun `items are summed per currency, never across`() {
        val totals = Totals.of(listOf(item(1, price = 100.0), item(2, price = 20.0, currency = "USD"), item(3, price = 5.0, currency = "USD")))
        assertEquals(listOf("INR" to 100.0, "USD" to 25.0), totals.inCurrencies("INR"))
    }

    @Test
    fun `items without a currency are in the app's, merged with ones that name it`() {
        val totals = Totals.of(listOf(item(1, price = 100.0), item(2, price = 50.0, currency = "INR"), item(3, price = 9.0, currency = "EUR")))
        assertEquals(listOf("INR" to 150.0, "EUR" to 9.0), totals.inCurrencies("INR"))
        assertEquals(150.0, totals.amountIn("INR"), 0.0)
    }

    @Test
    fun `app currency first, then the others by code`() {
        val totals = Totals(mapOf("USD" to 1.0, "EUR" to 2.0, null to 3.0, "AED" to 4.0))
        assertEquals(listOf("GBP", "AED", "EUR", "USD"), totals.inCurrencies("GBP").map { it.first })
    }

    @Test
    fun `nothing at all is a zero in the app currency`() {
        assertEquals(listOf("INR" to 0.0), Totals.Zero.inCurrencies("INR"))
        assertEquals(listOf("USD" to 7.0), Totals(mapOf(null to 0.0, "USD" to 7.0)).inCurrencies("INR"))
    }

    @Test
    fun `totals add up per currency`() {
        val sum = Totals(mapOf(null to 1.0, "USD" to 2.0)) + Totals(mapOf("USD" to 3.0, "EUR" to 4.0))
        assertEquals(Totals(mapOf(null to 1.0, "USD" to 5.0, "EUR" to 4.0)), sum)
    }
}
