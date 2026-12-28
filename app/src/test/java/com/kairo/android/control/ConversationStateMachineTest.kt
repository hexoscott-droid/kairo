package com.kairo.android.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationStateMachineTest {
    @Test
    fun fullConversationFlowUsesValidStates() {
        val machine = ConversationStateMachine()
        assertEquals(ConversationState.IDLE, machine.state)
        assertTrue(machine.transition(ConversationState.LISTENING))
        assertTrue(machine.transition(ConversationState.THINKING))
        assertTrue(machine.transition(ConversationState.ACTION_PENDING))
        assertTrue(machine.transition(ConversationState.SPEAKING))
        assertTrue(machine.transition(ConversationState.LISTENING))
        assertTrue(machine.transition(ConversationState.THINKING))
        assertTrue(machine.transition(ConversationState.EXECUTING))
        assertTrue(machine.transition(ConversationState.SPEAKING))
        assertTrue(machine.transition(ConversationState.LISTENING))
        assertTrue(machine.transition(ConversationState.IDLE))
    }

    @Test
    fun invalidTransitionIsRefused() {
        val machine = ConversationStateMachine(ConversationState.IDLE)
        assertFalse(machine.transition(ConversationState.EXECUTING))
        assertEquals(ConversationState.IDLE, machine.state)
        machine.force(ConversationState.EXECUTING)
        assertFalse(machine.transition(ConversationState.ACTION_PENDING))
        assertTrue(machine.transition(ConversationState.SPEAKING))
    }

    @Test
    fun errorStateCanRecoverThroughListening() {
        val machine = ConversationStateMachine(ConversationState.THINKING)
        assertTrue(machine.transition(ConversationState.ERROR))
        assertTrue(machine.transition(ConversationState.LISTENING))
        machine.reset()
        assertEquals(ConversationState.IDLE, machine.state)
    }
}
