package com.kairo.android.control

/** High-level conversation states used by the UI and voice layers. */
enum class ConversationState {
    IDLE,
    LISTENING,
    THINKING,
    ACTION_PENDING,
    EXECUTING,
    SPEAKING,
    ERROR
}

/**
 * Bounded conversation state machine. Invalid transitions are refused so a
 * late voice callback cannot move the UI backwards (for example from
 * EXECUTING to LISTENING). The pending action itself has its own persisted
 * machine in [ActionStateMachine].
 */
class ConversationStateMachine(initial: ConversationState = ConversationState.IDLE) {
    var state: ConversationState = initial
        private set

    fun transition(next: ConversationState): Boolean {
        if (next == state) return true
        if (next !in allowed(state)) return false
        state = next
        return true
    }

    fun force(next: ConversationState) {
        state = next
    }

    fun reset() {
        state = ConversationState.IDLE
    }

    companion object {
        fun allowed(from: ConversationState): Set<ConversationState> = when (from) {
            ConversationState.IDLE -> setOf(
                ConversationState.LISTENING,
                ConversationState.THINKING,
                ConversationState.SPEAKING,
                ConversationState.ERROR
            )
            ConversationState.LISTENING -> setOf(
                ConversationState.IDLE,
                ConversationState.THINKING,
                ConversationState.ERROR
            )
            ConversationState.THINKING -> setOf(
                ConversationState.IDLE,
                ConversationState.LISTENING,
                ConversationState.ACTION_PENDING,
                ConversationState.EXECUTING,
                ConversationState.SPEAKING,
                ConversationState.ERROR
            )
            ConversationState.ACTION_PENDING -> setOf(
                ConversationState.IDLE,
                ConversationState.LISTENING,
                ConversationState.THINKING,
                ConversationState.EXECUTING,
                ConversationState.SPEAKING,
                ConversationState.ERROR
            )
            ConversationState.EXECUTING -> setOf(
                ConversationState.THINKING,
                ConversationState.SPEAKING,
                ConversationState.LISTENING,
                ConversationState.IDLE,
                ConversationState.ERROR
            )
            ConversationState.SPEAKING -> setOf(
                ConversationState.IDLE,
                ConversationState.LISTENING,
                ConversationState.THINKING,
                ConversationState.ACTION_PENDING,
                ConversationState.EXECUTING,
                ConversationState.ERROR
            )
            ConversationState.ERROR -> setOf(
                ConversationState.IDLE,
                ConversationState.LISTENING,
                ConversationState.THINKING
            )
        }
    }
}
