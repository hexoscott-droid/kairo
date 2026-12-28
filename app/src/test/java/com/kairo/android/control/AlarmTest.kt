package com.kairo.android.control

import com.kairo.android.control.actions.AlarmBackend
import com.kairo.android.control.actions.AlarmEntry
import com.kairo.android.control.actions.AlarmOperations
import com.kairo.android.control.actions.AlarmStorage
import com.kairo.android.control.actions.AlarmTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AlarmTest {
    private val zone = TimeZone.getTimeZone("GMT+02:00")

    private fun at(hour: Int, minute: Int, second: Int = 0): Long {
        val calendar = Calendar.getInstance(zone)
        calendar.set(2026, Calendar.DECEMBER, 28, hour, minute, second)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    private class FakeStorage(var alarms: List<AlarmEntry> = emptyList()) : AlarmStorage {
        override fun load(): List<AlarmEntry> = alarms
        override fun save(alarms: List<AlarmEntry>) {
            this.alarms = alarms
        }
    }

    private class FakeBackend : AlarmBackend {
        var failSchedule = false
        var failCancel = false
        val scheduled = ArrayList<Pair<AlarmEntry, Long>>()
        val cancelled = ArrayList<AlarmEntry>()

        override fun schedule(entry: AlarmEntry, triggerAtMillis: Long): Boolean {
            if (failSchedule) return false
            scheduled.add(entry to triggerAtMillis)
            return true
        }

        override fun cancel(entry: AlarmEntry): Boolean {
            if (failCancel) return false
            cancelled.add(entry)
            return true
        }
    }

    // Example from the request: now 09:27, alarm 09:30 -> about 3 minutes.
    @Test
    fun remainingTimeFrom0927To0930IsThreeMinutes() {
        val now = at(9, 27)
        val target = AlarmTime.nextTriggerMillis(9, 30, now, zone)
        assertEquals(3L, AlarmTime.remainingMinutes(target, now))
        assertEquals("Faltam aproximadamente 3 minutos.", AlarmTime.describeRemaining(target, now))
    }

    @Test
    fun remainingTimeRoundsPartialMinutesUp() {
        val now = at(9, 27, 20)
        val target = AlarmTime.nextTriggerMillis(9, 30, now, zone)
        assertEquals(3L, AlarmTime.remainingMinutes(target, now))
    }

    @Test
    fun remainingTimeBelowOneMinuteAndZero() {
        val now = at(9, 30)
        assertEquals("Falta menos de 1 minuto.", AlarmTime.describeRemaining(now, now))
        assertEquals(0L, AlarmTime.remainingMinutes(now, now))
        assertEquals(1L, AlarmTime.remainingMinutes(now + 30_000L, now))
    }

    @Test
    fun timeAlreadyPassedTodayIsDetectedForTomorrowConfirmation() {
        assertFalse(AlarmTime.isPassedToday(9, 30, at(9, 27), zone))
        assertTrue(AlarmTime.isPassedToday(9, 30, at(9, 30), zone))
        assertTrue(AlarmTime.isPassedToday(9, 30, at(9, 31), zone))
    }

    @Test
    fun nextTriggerRollsToNextDayWhenTimeHasPassed() {
        val now = at(10, 0)
        val target = AlarmTime.nextTriggerMillis(9, 30, now, zone)
        assertTrue(target > now)
        assertTrue(target - now > 23 * 60 * 60 * 1000L)
        assertEquals(1410L, AlarmTime.remainingMinutes(target, now))
    }

    @Test
    fun nextTriggerUsesTheGivenTimeZone() {
        val now = at(9, 0)
        val east = AlarmTime.nextTriggerMillis(9, 30, now, TimeZone.getTimeZone("GMT+02:00"))
        val west = AlarmTime.nextTriggerMillis(9, 30, now, TimeZone.getTimeZone("GMT-05:00"))
        // Same wall time, different real instants because the zone differs.
        assertEquals(30 * 60 * 1000L, east - now)
        assertEquals((7 * 60 + 30) * 60 * 1000L, west - now)
    }

    @Test
    fun createConfirmsWithBackendAndReportsRemainingTime() {
        val storage = FakeStorage()
        val backend = FakeBackend()
        val ops = AlarmOperations(storage, backend, { at(9, 27) }, { zone })
        val result = ops.create(9, 30)
        assertTrue(result.isSuccess)
        val text = result.getOrThrow()
        assertTrue(text.contains("Alarme agendado para as 09:30"))
        assertTrue(text.contains("Faltam aproximadamente 3 minutos"))
        assertEquals(1, storage.alarms.size)
        assertEquals(1, backend.scheduled.size)
        assertEquals(at(9, 30), backend.scheduled[0].second)
    }

    @Test
    fun createDoesNotClaimSuccessWhenAndroidDoesNotConfirm() {
        val storage = FakeStorage()
        val backend = FakeBackend().apply { failSchedule = true }
        val ops = AlarmOperations(storage, backend, { at(9, 27) }, { zone })
        val result = ops.create(9, 30)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("nao confirmou"))
        assertTrue(storage.alarms.isEmpty())
    }

    @Test
    fun createRejectsInvalidTime() {
        val ops = AlarmOperations(FakeStorage(), FakeBackend(), { at(9, 27) }, { zone })
        assertTrue(ops.create(24, 0).isFailure)
        assertTrue(ops.create(9, 60).isFailure)
    }

    @Test
    fun createReplacesExistingAlarmAtSameTime() {
        val storage = FakeStorage()
        val backend = FakeBackend()
        val ops = AlarmOperations(storage, backend, { at(9, 27) }, { zone })
        ops.create(9, 30)
        ops.create(9, 30)
        assertEquals(1, storage.alarms.size)
    }

    @Test
    fun listUsesRealDeviceClockForRemainingTime() {
        var now = at(9, 27)
        val storage = FakeStorage()
        val backend = FakeBackend()
        val ops = AlarmOperations(storage, backend, { now }, { zone })
        ops.create(9, 30)
        val first = ops.list().getOrThrow()
        assertTrue(first.contains("09:30"))
        assertTrue(first.contains("Faltam aproximadamente 3 minutos"))
        now = at(9, 28)
        val second = ops.list().getOrThrow()
        assertTrue(second.contains("Faltam aproximadamente 2 minutos"))
    }

    @Test
    fun emptyListIsReportedTruthfully() {
        val ops = AlarmOperations(FakeStorage(), FakeBackend(), { at(9, 27) }, { zone })
        val text = ops.list().getOrThrow()
        assertTrue(text.contains("Nao ha alarmes"))
    }

    @Test
    fun remainingForTargetUsesDeviceClockAndStoredAlarm() {
        var now = at(9, 27)
        val storage = FakeStorage()
        val backend = FakeBackend()
        val ops = AlarmOperations(storage, backend, { now }, { zone })
        ops.create(9, 30)
        val text = ops.remaining("09:30").getOrThrow()
        assertTrue(text.contains("Para as 09:30"))
        assertTrue(text.contains("3 minutos"))
        now = at(9, 29)
        assertTrue(ops.remaining("09:30").getOrThrow().contains("1 minuto"))
        assertTrue(ops.remaining("08:00").isFailure)
    }

    @Test
    fun cancelOnlyRemovesConfirmedAlarm() {
        val storage = FakeStorage()
        val backend = FakeBackend()
        val ops = AlarmOperations(storage, backend, { at(9, 27) }, { zone })
        ops.create(9, 30)
        backend.failCancel = true
        val failed = ops.cancel("09:30")
        assertTrue(failed.isFailure)
        assertTrue(failed.exceptionOrNull()!!.message!!.contains("nao confirmou"))
        assertEquals(1, storage.alarms.size)

        backend.failCancel = false
        val done = ops.cancel("09:30").getOrThrow()
        assertEquals("Alarme das 09:30 cancelado.", done)
        assertTrue(storage.alarms.isEmpty())
        assertEquals(1, backend.cancelled.size)
    }

    @Test
    fun cancelUnknownAlarmFails() {
        val storage = FakeStorage()
        val backend = FakeBackend()
        val ops = AlarmOperations(storage, backend, { at(9, 27) }, { zone })
        ops.create(9, 30)
        assertTrue(ops.cancel("07:00").isFailure)
        assertEquals(1, storage.alarms.size)
    }

    @Test
    fun cancelAllAndNextSelectRealStoredAlarms() {
        val storage = FakeStorage()
        val backend = FakeBackend()
        val ops = AlarmOperations(storage, backend, { at(9, 27) }, { zone })
        ops.create(10, 0)
        ops.create(9, 30)
        val next = ops.cancel("proximo").getOrThrow()
        assertTrue(next.contains("09:30"))
        assertEquals(listOf("10:00"), storage.alarms.map { it.timeText })

        ops.create(9, 30)
        val all = ops.cancel("todos").getOrThrow()
        assertTrue(all.contains("09:30"))
        assertTrue(all.contains("10:00"))
        assertTrue(storage.alarms.isEmpty())
    }

    @Test
    fun repeatReschedulesAndMarksDaily() {
        val storage = FakeStorage()
        val backend = FakeBackend()
        val ops = AlarmOperations(storage, backend, { at(9, 27) }, { zone })
        ops.create(7, 30)
        val text = ops.repeat("07:30").getOrThrow()
        assertTrue(text.contains("todos os dias"))
        assertTrue(storage.alarms.single().repeatDaily)
        assertEquals(2, backend.scheduled.size)

        backend.failSchedule = true
        assertTrue(ops.repeat("07:30").isFailure)
    }

    @Test
    fun policyConfirmsAlarmActionsAndAllowsRemainingTime() {
        assertTrue(ActionPolicy.isAllowed("LIST_ALARMS"))
        assertTrue(ActionPolicy.isAllowed("ALARM_REMAINING"))
        assertTrue(ActionPolicy.isAllowed("CANCEL_ALARM"))
        assertTrue(ActionPolicy.isAllowed("REPEAT_ALARM"))
        assertTrue(ActionPolicy.requiresConfirmation("SET_ALARM"))
        assertTrue(ActionPolicy.requiresConfirmation("CANCEL_ALARM"))
        assertTrue(ActionPolicy.requiresConfirmation("REPEAT_ALARM"))
        assertFalse(ActionPolicy.requiresConfirmation("ALARM_REMAINING"))
        assertFalse(ActionPolicy.requiresConfirmation("LIST_ALARMS"))
    }

    @Test
    fun firedOneShotAlarmIsNotReportedAsTomorrowsAlarm() {
        val storage = FakeStorage()
        val backend = FakeBackend()
        var now = at(9, 27)
        val ops = AlarmOperations(storage, backend, { now }, { zone })
        ops.create(9, 30)
        now = at(9, 31)
        val list = ops.list().getOrThrow()
        assertTrue(list.contains("Nao ha alarmes ativos"))
        assertTrue(ops.remaining("09:30").isFailure)
        assertTrue(ops.remaining("proximo").isFailure)
    }

    @Test
    fun repeatingAlarmRollsForwardUsingTheSystemClock() {
        val storage = FakeStorage()
        val backend = FakeBackend()
        var now = at(9, 27)
        val ops = AlarmOperations(storage, backend, { now }, { zone })
        ops.create(9, 30, repeatDaily = true)
        now = at(9, 31)
        val text = ops.remaining("09:30").getOrThrow()
        assertTrue(text.contains("Para as 09:30"))
        assertTrue(text.contains("1439 minutos"))
    }

    @Test
    fun alarmEntryTimeTextIsFormatted() {
        assertEquals("07:05", AlarmEntry(1, 7, 5).timeText)
        assertNotNull(AlarmTime.parse("07:05"))
    }
}
