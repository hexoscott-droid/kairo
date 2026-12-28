package com.kairo.android.control

import com.kairo.android.control.actions.TimerBackend
import com.kairo.android.control.actions.TimerEntry
import com.kairo.android.control.actions.TimerOperations
import com.kairo.android.control.actions.TimerStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class TimerTest {
    private val zone = TimeZone.getTimeZone("GMT+02:00")

    private fun at(hour: Int, minute: Int): Long {
        val calendar = Calendar.getInstance(zone)
        calendar.set(2026, Calendar.DECEMBER, 28, hour, minute, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    private class FakeStorage(var timers: List<TimerEntry> = emptyList()) : TimerStorage {
        override fun load(): List<TimerEntry> = timers
        override fun save(timers: List<TimerEntry>) {
            this.timers = timers
        }
    }

    private class FakeBackend : TimerBackend {
        var fail = false
        val scheduled = ArrayList<Pair<Int, Long>>()
        val cancelled = ArrayList<Int>()
        override fun schedule(id: Int, endsAtMillis: Long): Boolean {
            if (fail) return false
            scheduled.add(id to endsAtMillis)
            return true
        }
        override fun cancel(id: Int): Boolean {
            if (fail) return false
            cancelled.add(id)
            return true
        }
    }

    @Test
    fun timerIsScheduledWithTheRealEndTimeAndListed() {
        val storage = FakeStorage()
        val backend = FakeBackend()
        val ops = TimerOperations(storage, backend, { at(10, 0) }, { zone })
        val text = ops.create(300).getOrThrow()
        assertTrue(text.contains("5 min"))
        assertTrue(text.contains("10:05"))
        assertTrue(text.contains("5 minutos"))
        assertEquals(1, backend.scheduled.size)
        assertEquals(at(10, 5), backend.scheduled.single().second)
        assertTrue(ops.list().getOrThrow().contains("5 min"))
    }

    @Test
    fun timerIsNotClaimedWhenAndroidDoesNotConfirm() {
        val storage = FakeStorage()
        val backend = FakeBackend().apply { fail = true }
        val ops = TimerOperations(storage, backend, { at(10, 0) }, { zone })
        val result = ops.create(60)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("nao confirmou"))
        assertTrue(storage.timers.isEmpty())
    }

    @Test
    fun invalidDurationIsRejected() {
        val ops = TimerOperations(FakeStorage(), FakeBackend(), { at(10, 0) }, { zone })
        assertTrue(ops.create(0).isFailure)
        assertTrue(ops.create(-5).isFailure)
        assertTrue(ops.create(25 * 3600L).isFailure)
    }

    @Test
    fun cancelOnlyRemovesConfirmedTimer() {
        val storage = FakeStorage()
        val backend = FakeBackend()
        var now = at(10, 0)
        val ops = TimerOperations(storage, backend, { now }, { zone })
        ops.create(300)
        ops.create(600)
        backend.fail = true
        assertTrue(ops.cancel("proximo").isFailure)
        assertEquals(2, storage.timers.size)

        backend.fail = false
        val text = ops.cancel("proximo").getOrThrow()
        assertTrue(text.contains("cancelado"))
        assertEquals(listOf(1), backend.cancelled)
        assertEquals(1, storage.timers.size)

        now = at(10, 20)
        assertEquals("Nao ha temporizadores ativos.", ops.list().getOrThrow())
    }
}
