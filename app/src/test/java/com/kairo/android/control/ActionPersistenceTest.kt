package com.kairo.android.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionPersistenceTest {
    private class MemoryPersistence(var saved: PersistedActionState? = null) : ActionPersistence {
        override fun load(): PersistedActionState? = saved
        override fun save(snapshot: PersistedActionState) {
            saved = snapshot
        }
        override fun clear() {
            saved = null
        }
    }

    private fun alarm() = PendingAction(
        action = "SET_ALARM",
        target = "10:30",
        message = "",
        repeat = false,
        fromVoice = true
    )

    @Test
    fun pendingConfirmationSurvivesProcessRestartAndRunsOnce() {
        var now = 1_000_000L
        val store = MemoryPersistence()
        val first = ActionStateMachine(clock = { now }, persistence = store)
        assertTrue(first.prepare(alarm()))
        assertTrue(first.awaitConfirmation())

        // New process: same persisted state, fresh machine instance.
        now += 5_000L
        val restored = ActionStateMachine(clock = { now }, persistence = store)
        assertTrue(restored.hasPendingConfirmation())
        assertEquals("10:30", restored.pending?.target)
        assertEquals(ActionState.WAITING_CONFIRMATION, restored.state)

        val auth = restored.authorize()
        assertTrue(auth is Authorization.Confirmed)
        assertFalse(restored.recoveredInterrupted)
        val second = ActionStateMachine(clock = { now }, persistence = store)
        assertEquals(ActionState.FAILED, second.state)
        assertTrue(second.recoveredInterrupted)
        assertNull(second.pending)
        assertEquals(Authorization.Ignored, second.authorize())
    }

    @Test
    fun interruptedExecutionIsNeverReplayedAfterRestart() {
        var now = 1_000_000L
        val store = MemoryPersistence()
        val first = ActionStateMachine(clock = { now }, persistence = store)
        first.prepare(alarm())
        first.awaitConfirmation()
        first.authorize()
        first.markVerifying()

        val restored = ActionStateMachine(clock = { now }, persistence = store)
        assertEquals(ActionState.FAILED, restored.state)
        assertTrue(restored.recoveredInterrupted)
        assertNull(restored.pending)
        assertFalse(restored.hasPendingConfirmation())
        assertEquals(Authorization.Ignored, restored.authorize())
        assertTrue(restored.hasRecentOutcome())
    }

    @Test
    fun expiredConfirmationIsCancelledOnRestart() {
        var now = 1_000_000L
        val store = MemoryPersistence()
        val first = ActionStateMachine(clock = { now }, persistence = store)
        first.prepare(alarm())
        first.awaitConfirmation()

        now += ActionStateMachine.DEFAULT_TIMEOUT_MS + 1
        val restored = ActionStateMachine(clock = { now }, persistence = store)
        assertEquals(ActionState.CANCELLED, restored.state)
        assertTrue(restored.recoveredExpired)
        assertNull(restored.pending)
        assertEquals(Authorization.Ignored, restored.authorize())
    }

    @Test
    fun completedOutcomeSurvivesBrieflySoRepeatedYesIsIgnored() {
        var now = 2_000_000L
        val store = MemoryPersistence()
        val first = ActionStateMachine(clock = { now }, persistence = store)
        first.prepare(alarm())
        first.awaitConfirmation()
        first.authorize()
        first.complete()

        now += 1_000L
        val restored = ActionStateMachine(clock = { now }, persistence = store)
        assertEquals(ActionState.COMPLETED, restored.state)
        assertTrue(restored.hasRecentOutcome())
        assertNull(restored.pending)
        assertEquals(Authorization.Ignored, restored.authorize())
    }

    @Test
    fun simChoiceIsPersistedInsidePendingAction() {
        val store = MemoryPersistence()
        val machine = ActionStateMachine(persistence = store)
        val pending = PendingAction(
            action = "CALL",
            target = "841234567",
            message = "",
            simSubscriptionId = 2,
            simLabel = "SIM 2 (Vodacom)"
        )
        machine.prepare(pending)
        machine.awaitConfirmation()
        val restored = ActionStateMachine(persistence = store)
        assertEquals(2, restored.pending?.simSubscriptionId)
        assertEquals("SIM 2 (Vodacom)", restored.pending?.simLabel)
        assertEquals(pending.id, restored.pending?.id)
    }
}
