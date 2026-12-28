package com.kairo.android.control

import com.kairo.android.api.IntentResult
import java.util.Collections
import java.util.UUID

/**
 * Structured operation request. It comes either from the local command brain
 * or from the AI intent endpoint. Only actions in [ActionPolicy.ALLOWED] can
 * be executed; free-form commands or code from the model are never run.
 */
data class StructuredIntent(
    val action: String,
    val target: String = "",
    val message: String = "",
    val repeat: Boolean = false,
    val simSubscriptionId: Int? = null,
    val simLabel: String = "",
    val requiresConfirmation: Boolean = false,
    val source: String = "local",
    /** Target app hint chosen by the plan (for example WhatsApp). */
    val app: String = ""
)

data class ExecutionResult(
    val success: Boolean,
    val message: String,
    val action: String,
    val operationId: String,
    val verified: Boolean,
    val errorCode: String? = null
)

/** Port implemented by [ActionDispatcher] (Android) and by test fakes. */
interface ActionExecutor {
    fun execute(
        action: String,
        target: String,
        message: String,
        repeat: Boolean,
        simSubscriptionId: Int?,
        simLabel: String
    ): Result<String>

    /** Same operation with an optional target app hint (for PREPARE_MESSAGE). */
    fun executeWithApp(
        action: String,
        target: String,
        message: String,
        repeat: Boolean,
        simSubscriptionId: Int?,
        simLabel: String,
        app: String
    ): Result<String> = execute(action, target, message, repeat, simSubscriptionId, simLabel)
}

/**
 * Central execution engine:
 * 1. validates the structured intent and its parameters;
 * 2. rejects duplicate operation ids (at-most-once execution);
 * 3. runs the allowed operation through the Android modules;
 * 4. returns only the real result reported by those modules.
 *
 * The engine never treats text produced by the AI as proof that an operation
 * happened. Success is reported only when the executor returns success after
 * the Android API confirmed the operation.
 */
class KairoExecutionEngine(
    private val executor: ActionExecutor,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    private val seenIds: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val idOrder = ArrayDeque<String>()

    fun newOperationId(): String = idGenerator()

    /** Returns null when the intent is valid, or a short error message. */
    fun validate(intent: StructuredIntent): String? {
        val action = intent.action
        if (!ActionPolicy.isAllowed(action)) return "acao nao permitida: $action"
        val target = intent.target.trim()
        return when (action) {
            "OPEN_APP", "CALL" -> if (target.isEmpty()) "destinatario ou aplicacao em falta" else null
            "PREPARE_MESSAGE" -> when {
                target.isEmpty() -> "destinatario em falta"
                intent.message.trim().isEmpty() -> "mensagem vazia"
                else -> null
            }
            "SET_ALARM" -> if (ActionPolicy.parseAlarmTime(target) == null) {
                "hora invalida: $target"
            } else {
                null
            }
            "CANCEL_ALARM", "REPEAT_ALARM" -> {
                val norm = ActionPolicy.normalize(target)
                val valid = norm == "proximo" || norm == "todos" ||
                    ActionPolicy.parseAlarmTime(target) != null
                if (valid) null else "alarme invalido: $target"
            }
            "ALARM_REMAINING" -> {
                if (target.isEmpty() || ActionPolicy.normalize(target) in setOf("proximo", "proximo alarme") ||
                    ActionPolicy.parseAlarmTime(target) != null
                ) {
                    null
                } else {
                    "alarme invalido: $target"
                }
            }
            "SET_TIMER" -> {
                val seconds = target.toLongOrNull()
                if (seconds == null || seconds <= 0 || seconds > MAX_TIMER_SECONDS) {
                    "duracao invalida: $target"
                } else {
                    null
                }
            }
            "SET_VOLUME" -> {
                val norm = ActionPolicy.normalize(target)
                val valid = norm in setOf(
                    "aumentar", "subir", "baixar", "diminuir", "silenciar", "mudo",
                    "maximo", "normal", "tocar"
                ) || norm.toIntOrNull()?.let { it in 0..100 } == true
                if (valid) null else "volume invalido: $target"
            }
            "OPEN_SETTINGS" -> if (target.isEmpty()) "definicao em falta" else null
            else -> null
        }
    }

    /**
     * Execute an intent at most once per operation id. A repeated id returns
     * DUPLICATE without calling the executor again.
     */
    fun execute(
        intent: StructuredIntent,
        operationId: String = newOperationId()
    ): ExecutionResult {
        val validation = validate(intent)
        if (validation != null) {
            return ExecutionResult(
                success = false,
                message = "Nao consegui: $validation.",
                action = intent.action,
                operationId = operationId,
                verified = false,
                errorCode = "INVALID_INTENT"
            )
        }
        val id = operationId.trim().ifEmpty { newOperationId() }
        if (!remember(id)) {
            return ExecutionResult(
                success = false,
                message = "Essa acao ja foi executada. Nao repeti.",
                action = intent.action,
                operationId = id,
                verified = false,
                errorCode = "DUPLICATE"
            )
        }
        return try {
            val result = executor.executeWithApp(
                action = intent.action,
                target = intent.target.trim(),
                message = intent.message,
                repeat = intent.repeat,
                simSubscriptionId = intent.simSubscriptionId,
                simLabel = intent.simLabel,
                app = intent.app
            )
            if (result.isSuccess) {
                ExecutionResult(
                    success = true,
                    message = result.getOrNull() ?: "Feito.",
                    action = intent.action,
                    operationId = id,
                    verified = true,
                    errorCode = null
                )
            } else {
                ExecutionResult(
                    success = false,
                    message = result.exceptionOrNull()?.message ?: "erro desconhecido",
                    action = intent.action,
                    operationId = id,
                    verified = false,
                    errorCode = "EXECUTION_FAILED"
                )
            }
        } catch (e: Exception) {
            ExecutionResult(
                success = false,
                message = e.message ?: "erro inesperado",
                action = intent.action,
                operationId = id,
                verified = false,
                errorCode = "EXCEPTION"
            )
        }
    }

    private fun remember(id: String): Boolean {
        if (!seenIds.add(id)) return false
        synchronized(idOrder) {
            idOrder.addLast(id)
            while (idOrder.size > MAX_REMEMBERED_IDS) {
                seenIds.remove(idOrder.removeFirst())
            }
        }
        return true
    }

    companion object {
        private const val MAX_REMEMBERED_IDS = 200
        private const val MAX_TIMER_SECONDS = 24L * 60L * 60L
    }
}

/**
 * Converts a structured AI intent into an allowed Android operation. Unknown
 * or unsupported intents return null; they are never guessed or executed.
 */
object AiIntentMapper {
    fun map(intent: IntentResult): StructuredIntent? {
        val action = when (intent.intent.trim().uppercase()) {
            "OPEN_APP" -> "OPEN_APP"
            "CALL" -> "CALL"
            "SEND_MESSAGE" -> "PREPARE_MESSAGE"
            "READ_NOTIFICATIONS" -> "READ_NOTIFICATIONS"
            "GET_TIME" -> "GET_TIME"
            "GET_DATE" -> "GET_DATE"
            "GET_BATTERY" -> "GET_BATTERY"
            "OPEN_SETTINGS" -> "OPEN_SETTINGS"
            "SET_VOLUME" -> "SET_VOLUME"
            // CLOSE_APP, SEARCH, SET_BRIGHTNESS, MEMORY_* and CHAT are not
            // silently converted into a different operation.
            else -> return null
        }
        val target = when (action) {
            "OPEN_APP" -> intent.application.ifBlank { intent.target }
            "CALL", "PREPARE_MESSAGE" -> intent.recipient.ifBlank { intent.target }
            "OPEN_SETTINGS" -> intent.application.ifBlank { intent.target }.ifBlank { intent.query }
            "SET_VOLUME" -> intent.query.ifBlank { intent.target }
            else -> intent.target
        }.trim()
        if (action !in ActionPolicy.ALLOWED) return null
        return StructuredIntent(
            action = action,
            target = target,
            message = intent.message.trim(),
            repeat = false,
            requiresConfirmation = intent.requiresConfirmation ||
                ActionPolicy.requiresConfirmation(action),
            source = "ai"
        )
    }
}
