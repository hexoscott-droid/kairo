package com.kairo.android.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionStateMachineTest {
    private var now = 1_000_000L
    private val machine = ActionStateMachine(clock = { now })

    private fun prepareAlarm(): PendingAction {
        val action = PendingAction(
            action = "SET_ALARM",
            target = "10:30",
            message = "",
            repeat = false,
            fromVoice = true
        )
        assertTrue(machine.prepare(action))
        assertEquals(ActionState.PREPARED, machine.state)
        assertTrue(machine.awaitConfirmation())
        assertEquals(ActionState.WAITING_CONFIRMATION, machine.state)
        return action
    }

    @Test
    fun confirmationRunsThePendingActionOnce() {
        prepareAlarm()
        val first = machine.authorize()
        assertTrue(first is Authorization.Confirmed)
        assertEquals("SET_ALARM", (first as Authorization.Confirmed).pending.action)
        assertEquals(ActionState.EXECUTING, machine.state)

        // Repeated confirmation while executing must not run it again.
        assertEquals(Authorization.Ignored, machine.authorize())

        assertTrue(machine.markVerifying())
        assertEquals(ActionState.VERIFYING, machine.state)
        assertTrue(machine.complete())
        assertEquals(ActionState.COMPLETED, machine.state)
        assertNull(machine.pending)
    }

    @Test
    fun repeatedConfirmationAfterCompletionIsIgnored() {
        prepareAlarm()
        machine.authorize()
        machine.markVerifying()
        machine.complete()
        // A second "sim" is ignored and the outcome stays recent.
        assertEquals(Authorization.Ignored, machine.authorize())
        assertTrue(machine.hasRecentOutcome())
        assertNull(machine.pending)
        machine.acknowledgeOutcome()
        assertEquals(ActionState.IDLE, machine.state)
        assertFalse(machine.hasRecentOutcome())
    }

    @Test
    fun refusalCancelsWithoutExecuting() {
        prepareAlarm()
        assertTrue(machine.cancel())
        assertEquals(ActionState.CANCELLED, machine.state)
        assertNull(machine.pending)
        assertEquals(Authorization.Ignored, machine.authorize())
        assertFalse(machine.hasPendingConfirmation())
    }

    @Test
    fun expiredPendingActionIsNeverExecuted() {
        prepareAlarm()
        now += ActionStateMachine.DEFAULT_TIMEOUT_MS
        val result = machine.authorize()
        assertTrue(result is Authorization.Expired)
        assertEquals(ActionState.CANCELLED, machine.state)
        assertNull(machine.pending)
        // Another confirmation after expiry still does nothing.
        assertEquals(Authorization.Ignored, machine.authorize())
    }

    @Test
    fun newRequestReplacesPendingAction() {
        prepareAlarm()
        assertTrue(machine.clearPending())
        assertEquals(ActionState.IDLE, machine.state)
        assertNull(machine.pending)
        assertEquals(Authorization.Ignored, machine.authorize())
    }

    @Test
    fun cannotPrepareWhileAnotherActionIsExecuting() {
        prepareAlarm()
        machine.authorize()
        val second = PendingAction("OPEN_APP", "whatsapp", "")
        assertFalse(machine.prepare(second))
        assertEquals(ActionState.EXECUTING, machine.state)
        machine.reset()
        assertEquals(ActionState.EXECUTING, machine.state)
    }

    @Test
    fun failureClearsPendingAndAllowsNextAction() {
        prepareAlarm()
        machine.authorize()
        machine.markVerifying()
        assertTrue(machine.fail())
        assertEquals(ActionState.FAILED, machine.state)
        assertNull(machine.pending)
        assertTrue(machine.hasRecentOutcome())
        machine.acknowledgeOutcome()
        assertTrue(machine.prepare(PendingAction("OPEN_APP", "whatsapp", "")))
        assertTrue(machine.awaitConfirmation())
        assertEquals(ActionState.WAITING_CONFIRMATION, machine.state)
    }

    @Test
    fun completeOnlyWorksAfterAuthorization() {
        prepareAlarm()
        assertFalse(machine.complete())
        assertFalse(machine.fail())
        assertEquals(ActionState.WAITING_CONFIRMATION, machine.state)
        assertEquals(1000_000L, now)
    }
}
