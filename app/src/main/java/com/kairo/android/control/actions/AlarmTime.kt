package com.kairo.android.control.actions

import com.kairo.android.control.ActionPolicy
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.ceil

/**
 * Alarm time calculations using the device clock and local time zone.
 * Pure Kotlin so the remaining-time logic can be tested with a fixed clock.
 */
object AlarmTime {
    fun format(hour: Int, minute: Int): String = ActionPolicy.formatAlarmTime(hour, minute)

    fun parse(value: String): Pair<Int, Int>? = ActionPolicy.parseAlarmTime(value)

    /** Next real occurrence of hour:minute in the given time zone. */
    fun nextTriggerMillis(
        hour: Int,
        minute: Int,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val calendar = Calendar.getInstance(timeZone)
        calendar.timeInMillis = nowMillis
        calendar.set(Calendar.HOUR_OF_DAY, hour)
        calendar.set(Calendar.MINUTE, minute)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        if (calendar.timeInMillis <= nowMillis) {
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return calendar.timeInMillis
    }

    /** True when hour:minute today is already in the past (or exactly now). */
    fun isPassedToday(
        hour: Int,
        minute: Int,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val calendar = Calendar.getInstance(timeZone)
        calendar.timeInMillis = nowMillis
        calendar.set(Calendar.HOUR_OF_DAY, hour)
        calendar.set(Calendar.MINUTE, minute)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis <= nowMillis
    }

    /** Approximate whole minutes left, rounded up so a partial minute counts. */
    fun remainingMinutes(targetMillis: Long, nowMillis: Long): Long {
        val diff = targetMillis - nowMillis
        if (diff <= 0L) return 0L
        return ceil(diff / 60_000.0).toLong()
    }

    fun describeRemaining(targetMillis: Long, nowMillis: Long): String {
        val minutes = remainingMinutes(targetMillis, nowMillis)
        return when {
            minutes <= 0L -> "Falta menos de 1 minuto."
            minutes == 1L -> "Falta aproximadamente 1 minuto."
            else -> "Faltam aproximadamente $minutes minutos."
        }
    }
}
