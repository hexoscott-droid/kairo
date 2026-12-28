package com.kairo.android.control

import java.util.UUID

/**
 * Lifecycle of a pending Android action:
 * IDLE -> PREPARED -> WAITING_CONFIRMATION -> EXECUTING -> VERIFYING ->
 * COMPLETED | FAILED, or CANCELLED on refusal, timeout or a new request.
 *
 * The machine guarantees that a confirmation runs an action at most once:
 * authorize() moves WAITING_CONFIRMATION to EXECUTING and any second call is
 * ignored until a new action is prepared. Every transition is persisted so a
 * pending confirmation survives a process restart. An action that was already
 * EXECUTING or VERIFYING when the process died is marked FAILED and is never
 * replayed automatically, because the external effect may already have happened.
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
    val fromVoice: Boolean = false,
    val simSubscriptionId: Int? = null,
    val simLabel: String = "",
    val app: String = "",
    val id: String = UUID.randomUUID().toString()
)

sealed class Authorization {
    data class Confirmed(val pending: PendingAction) : Authorization()
    data class Expired(val pending: PendingAction) : Authorization()
    object Ignored : Authorization()
}

data class PersistedActionState(
    val state: String = ActionState.IDLE.name,
    val pending: PendingAction? = null,
    val expiresAtMs: Long = 0L,
    val outcomeAtMs: Long = 0L
)

interface ActionPersistence {
    fun load(): PersistedActionState?
    fun save(snapshot: PersistedActionState)
    fun clear()
}

class ActionStateMachine(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val persistence: ActionPersistence? = null
) {
    var state: ActionState = ActionState.IDLE
        private set
    var pending: PendingAction? = null
        private set

    /** True after restore when an action was interrupted mid-execution. */
    var recoveredInterrupted: Boolean = false
        private set

    /** True after restore when a saved confirmation had already expired. */
    var recoveredExpired: Boolean = false
        private set

    private var expiresAtMs: Long = 0L
    private var outcomeAtMs: Long = 0L

    init {
        restore()
    }

    fun hasPendingConfirmation(): Boolean =
        pending != null && state == ActionState.WAITING_CONFIRMATION

    fun isWaitingForConfirmation(): Boolean = state == ActionState.WAITING_CONFIRMATION

    fun prepare(action: PendingAction): Boolean {
        if (state == ActionState.EXECUTING || state == ActionState.VERIFYING) return false
        pending = action
        expiresAtMs = clock() + timeoutMs
        recoveredInterrupted = false
        recoveredExpired = false
        state = ActionState.PREPARED
        persist()
        return true
    }

    fun awaitConfirmation(): Boolean {
        if (state != ActionState.PREPARED || pending == null) return false
        state = ActionState.WAITING_CONFIRMATION
        persist()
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
                    persist()
                    Authorization.Ignored
                } else if (clock() >= expiresAtMs) {
                    pending = null
                    state = ActionState.CANCELLED
                    outcomeAtMs = clock()
                    persist()
                    Authorization.Expired(current)
                } else {
                    state = ActionState.EXECUTING
                    persist()
                    Authorization.Confirmed(current)
                }
            }
            else -> Authorization.Ignored
        }
    }

    fun markVerifying(): Boolean {
        if (state != ActionState.EXECUTING) return false
        state = ActionState.VERIFYING
        persist()
        return true
    }

    fun complete(): Boolean {
        if (state != ActionState.EXECUTING && state != ActionState.VERIFYING) return false
        pending = null
        state = ActionState.COMPLETED
        outcomeAtMs = clock()
        persist()
        return true
    }

    fun fail(): Boolean {
        if (state != ActionState.EXECUTING && state != ActionState.VERIFYING) return false
        pending = null
        state = ActionState.FAILED
        outcomeAtMs = clock()
        persist()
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
        persist()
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
        persist()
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
            pending = null
            persist()
        }
    }

    fun reset() {
        if (state == ActionState.EXECUTING || state == ActionState.VERIFYING) return
        pending = null
        state = ActionState.IDLE
        recoveredInterrupted = false
        recoveredExpired = false
        persist()
    }

    private fun restore() {
        val saved = persistence?.load() ?: return
        val savedState = try {
            ActionState.valueOf(saved.state)
        } catch (e: Exception) {
            ActionState.IDLE
        }
        pending = saved.pending
        expiresAtMs = saved.expiresAtMs
        outcomeAtMs = saved.outcomeAtMs
        val now = clock()
        state = when (savedState) {
            ActionState.EXECUTING, ActionState.VERIFYING -> {
                // The process died during or just after the external action.
                // Never run it again; report that the result is uncertain.
                pending = null
                outcomeAtMs = now
                recoveredInterrupted = true
                ActionState.FAILED
            }
            ActionState.PREPARED, ActionState.WAITING_CONFIRMATION -> {
                when {
                    pending == null -> {
                        pending = null
                        ActionState.IDLE
                    }
                    expiresAtMs <= now -> {
                        pending = null
                        outcomeAtMs = now
                        recoveredExpired = true
                        ActionState.CANCELLED
                    }
                    savedState == ActionState.PREPARED -> ActionState.WAITING_CONFIRMATION
                    else -> ActionState.WAITING_CONFIRMATION
                }
            }
            ActionState.COMPLETED, ActionState.FAILED, ActionState.CANCELLED -> {
                pending = null
                if (now - outcomeAtMs > timeoutMs) {
                    outcomeAtMs = 0L
                    ActionState.IDLE
                } else {
                    savedState
                }
            }
            ActionState.IDLE -> {
                pending = null
                ActionState.IDLE
            }
        }
        persist()
    }

    private fun persist() {
        persistence?.save(
            PersistedActionState(
                state = state.name,
                pending = pending,
                expiresAtMs = expiresAtMs,
                outcomeAtMs = outcomeAtMs
            )
        )
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 60_000L
    }
}
