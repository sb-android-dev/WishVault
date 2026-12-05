package com.sbdev.project.wishvault.domain.pricecheck

import java.util.Calendar
import java.util.TimeZone
import kotlin.random.Random

/**
 * When the daily price check runs: a minute between [FIRST_MINUTE] (07:00) and [LAST_MINUTE]
 * (10:00) in the phone's own time zone, picked once per install so phones spread out instead of
 * all asking shops (and the server) at 08:00 sharp.
 */
object DailyCheckTime {
    const val FIRST_MINUTE = 7 * 60
    const val LAST_MINUTE = 10 * 60

    /** A minute of the day in [FIRST_MINUTE, LAST_MINUTE). */
    fun pickMinute(random: Random = Random.Default): Int = random.nextInt(FIRST_MINUTE, LAST_MINUTE)

    /**
     * Milliseconds from [nowMs] to the next [minuteOfDay] in [zone] that is at least [minGapMs]
     * away (so a run that just happened, or ran late, isn't followed by another the same day).
     */
    fun delayUntilNext(nowMs: Long, zone: TimeZone, minuteOfDay: Int, minGapMs: Long = MIN_GAP_MS): Long {
        val next = Calendar.getInstance(zone).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
            set(Calendar.MINUTE, minuteOfDay % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        while (next.timeInMillis - nowMs < minGapMs) next.add(Calendar.DAY_OF_MONTH, 1)
        return next.timeInMillis - nowMs
    }

    const val MIN_GAP_MS = 60 * 60 * 1000L
}
