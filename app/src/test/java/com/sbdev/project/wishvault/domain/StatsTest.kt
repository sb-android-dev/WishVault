package com.sbdev.project.wishvault.domain

import com.sbdev.project.wishvault.books
import com.sbdev.project.wishvault.domain.model.Priority
import com.sbdev.project.wishvault.electronics
import com.sbdev.project.wishvault.item
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class StatsTest {

    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 11, 19)
    private fun millis(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()

    @Test
    fun `totals, spending periods and breakdowns`() {
        val items = listOf(
            item(1, price = 300.0, priority = Priority.HIGH),
            item(2, price = 100.0, category = books, targetPrice = 120.0),
            item(3, price = 50.0, purchased = true, purchasedAt = millis(today.withDayOfMonth(2))),
            item(4, price = 70.0, purchased = true, purchasedAt = millis(LocalDate.of(2026, 1, 10))),
            item(5, price = 25.0, purchased = true, purchasedAt = millis(LocalDate.of(2025, 12, 31))),
            item(6, price = 200.0, targetDate = millis(today.plusDays(3))),
            item(7, price = 10.0, targetDate = millis(today.minusDays(1))),
        )

        val stats = computeStats(items, today, "INR", zone)

        assertEquals(610.0, stats.pendingTotal.amountIn("INR"), 0.001)
        assertEquals(4, stats.pendingCount)
        assertEquals(145.0, stats.purchasedTotal.amountIn("INR"), 0.001)
        assertEquals(50.0, stats.spentThisMonth.amountIn("INR"), 0.001)
        assertEquals(120.0, stats.spentThisYear.amountIn("INR"), 0.001)
        assertEquals(152.5, stats.averagePrice.amountIn("INR"), 0.001)

        assertEquals(listOf(electronics.id, books.id), stats.byCategory.map { it.category.id })
        assertEquals(510.0 / 610.0, stats.byCategory.first().share.toDouble(), 0.001)
        assertEquals(300.0, stats.byPriority[Priority.HIGH]!!.amountIn("INR"), 0.001)
        assertEquals(310.0, stats.byPriority[Priority.MEDIUM]!!.amountIn("INR"), 0.001)

        // Past target dates aren't "upcoming".
        assertEquals(listOf(6L), stats.upcoming.map { it.id })
        assertEquals(listOf(2L), stats.atTargetPrice.map { it.id })
    }

    @Test
    fun `empty list gives zeroes`() {
        val stats = computeStats(emptyList(), today, "INR", zone)
        assertEquals(listOf("INR" to 0.0), stats.pendingTotal.inCurrencies("INR"))
        assertEquals(listOf("INR" to 0.0), stats.averagePrice.inCurrencies("INR"))
        assertEquals(emptyList<Any>(), stats.byCategory)
    }

    @Test
    fun `mixed currencies are totalled and averaged per currency, bars use the app currency`() {
        val items = listOf(
            item(1, price = 300.0),
            item(2, price = 100.0, currency = "INR", category = books),
            item(3, price = 40.0, currency = "USD", category = books),
            item(4, price = 20.0, currency = "USD"),
        )

        val stats = computeStats(items, today, "INR", zone)

        assertEquals(listOf("INR" to 400.0, "USD" to 60.0), stats.pendingTotal.inCurrencies("INR"))
        assertEquals(listOf("INR" to 200.0, "USD" to 30.0), stats.averagePrice.inCurrencies("INR"))
        assertEquals(listOf(electronics.id, books.id), stats.byCategory.map { it.category.id })
        assertEquals(0.75, stats.byCategory.first().share.toDouble(), 0.001)
        assertEquals(listOf("INR" to 100.0, "USD" to 40.0), stats.byCategory.last().total.inCurrencies("INR"))
    }
}
