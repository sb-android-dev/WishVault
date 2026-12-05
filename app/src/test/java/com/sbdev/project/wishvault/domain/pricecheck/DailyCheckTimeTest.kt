package com.sbdev.project.wishvault.domain.pricecheck

import java.util.Calendar
import java.util.TimeZone
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyCheckTimeTest {

    private val kolkata = TimeZone.getTimeZone("Asia/Kolkata")
    private val hour = 60 * 60 * 1000L

    private fun at(zone: TimeZone, day: Int, h: Int, m: Int = 0): Long =
        Calendar.getInstance(zone).apply {
            clear()
            set(2026, Calendar.DECEMBER, day, h, m, 0)
        }.timeInMillis

    @Test
    fun `picked minutes fall between 7 and 10 in the morning`() {
        val random = Random(42)
        repeat(1_000) {
            val minute = DailyCheckTime.pickMinute(random)
            assertTrue(minute in DailyCheckTime.FIRST_MINUTE until DailyCheckTime.LAST_MINUTE)
        }
    }

    @Test
    fun `before the slot, the check runs later the same day`() {
        val now = at(kolkata, 4, 6, 0)
        assertEquals(2 * hour + 15 * 60_000L, DailyCheckTime.delayUntilNext(now, kolkata, 8 * 60 + 15))
    }

    @Test
    fun `after the slot, the check runs the next morning`() {
        val now = at(kolkata, 4, 9, 0)
        assertEquals(23 * hour, DailyCheckTime.delayUntilNext(now, kolkata, 8 * 60))
    }

    @Test
    fun `a slot less than the minimum gap away moves to the next day`() {
        val now = at(kolkata, 4, 7, 45)
        assertEquals(24 * hour + 15 * 60_000L, DailyCheckTime.delayUntilNext(now, kolkata, 8 * 60))
    }

    @Test
    fun `the slot is local time in the phone's zone`() {
        val london = TimeZone.getTimeZone("Europe/London")
        val now = at(london, 4, 0, 0)
        val next = now + DailyCheckTime.delayUntilNext(now, london, 8 * 60)
        val local = Calendar.getInstance(london).apply { timeInMillis = next }
        assertEquals(8, local.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, local.get(Calendar.MINUTE))
    }
}
