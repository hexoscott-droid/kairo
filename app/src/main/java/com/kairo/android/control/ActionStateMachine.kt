package com.kairo.android.control

/**
 * Lifecycle of a pending Android action:
 * IDLE -> PREPARED -> WAITING_CONFIRMATION -> EXECUTING -> VERIFYING ->
 * COMPLETED | FAILED, or CANCELLED on refusal, timeout or a new request.
 *
 * The machine guarantees that a confirmation runs an action at most once:
 * authorize() moves WAITING_CONFIRMATION to EXECUTING and any second call is
 * ignored until a new action is prepared.
 */
enum class ActionState {
    IDLE,
    PREPARED,
    WAITING_CONFIRMATION,
    EXECUTING,
    VERIFYING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class PendingAction(
    val action: String,
    val target: String,
    val message: String,
    val repeat: Boolean = false,
    val fromVoice: Boolean = false
)

sealed class Authorization {
    data class Confirmed(val pending: PendingAction) : Authorization()
    data class Expired(val pending: PendingAction) : Authorization()
    object Ignored : Authorization()
}

class ActionStateMachine(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS
) {
    var state: ActionState = ActionState.IDLE
        private set
    var pending: PendingAction? = null
        private set

    private var expiresAtMs: Long = 0L
    private var outcomeAtMs: Long = 0L

    fun hasPendingConfirmation(): Boolean =
        pending != null && state == ActionState.WAITING_CONFIRMATION

    fun isWaitingForConfirmation(): Boolean = state == ActionState.WAITING_CONFIRMATION

    fun prepare(action: PendingAction): Boolean {
        if (state == ActionState.EXECUTING || state == ActionState.VERIFYING) return false
        pending = action
        expiresAtMs = clock() + timeoutMs
        state = ActionState.PREPARED
        return true
    }

    fun awaitConfirmation(): Boolean {
        if (state != ActionState.PREPARED || pending == null) return false
        state = ActionState.WAITING_CONFIRMATION
        return true
    }

    /** True when a confirming answer arrived after the pending action expired. */
    fun isExpired(): Boolean {
        if (state != ActionState.WAITING_CONFIRMATION || pending == null) return false
        return clock() >= expiresAtMs
    }

    /**
     * Authorize the pending action. A yes runs it once: the state becomes
     * EXECUTING and later calls return Ignored. An expired action is cancelled.
     */
    fun authorize(): Authorization {
        return when (state) {
            ActionState.WAITING_CONFIRMATION -> {
                val current = pending
                if (current == null) {
                    state = ActionState.IDLE
                    Authorization.Ignored
                } else if (clock() >= expiresAtMs) {
                    pending = null
                    state = ActionState.CANCELLED
                    outcomeAtMs = clock()
                    Authorization.Expired(current)
                } else {
                    state = ActionState.EXECUTING
                    Authorization.Confirmed(current)
                }
            }
            else -> Authorization.Ignored
        }
    }

    fun markVerifying(): Boolean {
        if (state != ActionState.EXECUTING) return false
        state = ActionState.VERIFYING
        return true
    }

    fun complete(): Boolean {
        if (state != ActionState.EXECUTING && state != ActionState.VERIFYING) return false
        pending = null
        state = ActionState.COMPLETED
        outcomeAtMs = clock()
        return true
    }

    fun fail(): Boolean {
        if (state != ActionState.EXECUTING && state != ActionState.VERIFYING) return false
        pending = null
        state = ActionState.FAILED
        outcomeAtMs = clock()
        return true
    }

    /** Cancel a prepared or waiting action. Returns false when nothing is pending. */
    fun cancel(): Boolean {
        if (state != ActionState.PREPARED && state != ActionState.WAITING_CONFIRMATION) {
            return false
        }
        pending = null
        state = ActionState.CANCELLED
        outcomeAtMs = clock()
        return true
    }

    /**
     * A different request replaces a pending action. An expired action is
     * reported as true so the caller can discard it.
     */
    fun clearPending(): Boolean {
        if (state != ActionState.PREPARED && state != ActionState.WAITING_CONFIRMATION) {
            return false
        }
        pending = null
        state = ActionState.IDLE
        return true
    }

    /** Keep the last outcome briefly so a repeated confirmation is ignored. */
    fun hasRecentOutcome(): Boolean {
        val finished = state == ActionState.COMPLETED ||
            state == ActionState.FAILED ||
            state == ActionState.CANCELLED
        return finished && clock() - outcomeAtMs <= timeoutMs
    }

    fun acknowledgeOutcome() {
        if (state == ActionState.COMPLETED ||
            state == ActionState.FAILED ||
            state == ActionState.CANCELLED
        ) {
            state = ActionState.IDLE
        }
    }

    fun reset() {
        if (state == ActionState.EXECUTING || state == ActionState.VERIFYING) return
        pending = null
        state = ActionState.IDLE
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 60_000L
    }
}
