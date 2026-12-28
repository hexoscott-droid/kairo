package com.kairo.android.control.plan

import com.kairo.android.control.ActionPolicy
import com.kairo.android.security.ExecutionLimits
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

enum class PlanStepState { PENDING, RUNNING, COMPLETED, FAILED, SKIPPED, CANCELLED }

enum class PlanState { RUNNING, WAITING_AUTHORIZATION, COMPLETED, FAILED, CANCELLED }

data class PlanStep(
    val id: String,
    val order: Int,
    val action: String,
    val target: String = "",
    val message: String = "",
    val app: String = "",
    val repeat: Boolean = false,
    val description: String = "",
    val dependsOn: List<String> = emptyList(),
    val requiresConfirmation: Boolean = false,
    val maxAttempts: Int = 1,
    val timeoutMs: Long = ExecutionLimits.DEFAULT_STEP_TIMEOUT_MS,
    val state: PlanStepState = PlanStepState.PENDING,
    val attempts: Int = 0,
    val error: String = ""
)

data class TaskPlan(
    val id: String,
    val request: String,
    val steps: List<PlanStep>,
    val state: PlanState = PlanState.RUNNING,
    val currentStepId: String = "",
    val error: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

data class PlanParse(val plan: TaskPlan? = null, val clarification: String? = null)

data class PlanSnapshot(
    val plan: TaskPlan,
    val executedStepIds: List<String> = emptyList(),
    val resolved: Map<String, String> = emptyMap()
)

interface PlanPersistence {
    fun load(): PlanSnapshot?
    fun save(snapshot: PlanSnapshot)
    fun clear()
}

data class StepResult(
    val success: Boolean,
    val value: String = "",
    val message: String = ""
)

interface PlanControl {
    fun isCancelled(): Boolean
}

interface PlanStepExecutor {
    fun execute(step: PlanStep, control: PlanControl): StepResult
}

data class PlanRunResult(
    val plan: TaskPlan?,
    val authStep: PlanStep? = null,
    val message: String = ""
) {
    val needsAuthorization: Boolean get() = authStep != null
}

/**
 * Turns a complex Portuguese request into small ordered steps with explicit
 * dependencies. It only builds plans for known Android operations; anything
 * it cannot parse is returned as a clarification instead of being guessed.
 */
class KairoTaskPlanner(
    private val now: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { "plan-" + UUID.randomUUID().toString().take(8) }
) {
    fun isMultiStep(text: String): Boolean = plan(text).plan != null

    fun plan(request: String): PlanParse {
        val raw = request.trim()
        if (raw.isEmpty()) return PlanParse()
        val normalized = friendlyNormalize(raw)
        val clauses = splitClauses(normalized)
        if (clauses.size < 2) return PlanParse()
        if (clauses.size > ExecutionLimits.MAX_PLAN_STEPS) {
            return PlanParse(clarification = "O pedido tem demasiadas etapas. Divida em pedidos mais curtos.")
        }
        val steps = ArrayList<PlanStep>()
        var contactTarget = ""
        var openedApp = ""
        var index = 0
        for (clause in clauses) {
            index++
            val trimmed = clause.trim()
            if (trimmed.isEmpty()) continue
            val open = parseOpen(trimmed)
            if (open != null) {
                openedApp = open
                steps.add(makeStep(index, "OPEN_APP", open, "", false, "Abrir $open", steps))
                continue
            }
            val find = parseFindContact(trimmed)
            if (find != null) {
                contactTarget = find
                steps.add(
                    makeStep(
                        index, "RESOLVE_CONTACT", find, "", false,
                        "Encontrar o contacto $find", steps, maxAttempts = 2
                    )
                )
                continue
            }
            val message = parseMessage(trimmed)
            if (message != null) {
                val recipient = message.recipient.ifBlank { contactTarget }
                if (recipient.isBlank()) {
                    return PlanParse(clarification = "Para quem quer enviar a mensagem?")
                }
                if (message.message.isBlank()) {
                    return PlanParse(clarification = "O que devo escrever na mensagem para $recipient?")
                }
                steps.add(
                    makeStep(
                        index, "PREPARE_MESSAGE", recipient, message.message, false,
                        "Preparar mensagem para $recipient, apresentar o conteudo e pedir autorizacao",
                        steps, requiresConfirmation = true, app = openedApp
                    )
                )
                continue
            }
            val call = parseCall(trimmed)
            if (call != null) {
                steps.add(
                    makeStep(
                        index, "CALL", call, "", false, "Confirmar e ligar para $call",
                        steps, requiresConfirmation = true
                    )
                )
                continue
            }
            val alarm = parseAlarm(trimmed)
            if (alarm != null) {
                steps.add(
                    makeStep(
                        index, "SET_ALARM", alarm.first, "", alarm.second,
                        "Confirmar e criar alarme para as ${alarm.first}",
                        steps, requiresConfirmation = true
                    )
                )
                continue
            }
            val timer = parseTimer(trimmed)
            if (timer != null) {
                steps.add(
                    makeStep(
                        index, "SET_TIMER", timer, "", false,
                        "Confirmar e criar temporizador de $timer segundos",
                        steps, requiresConfirmation = true
                    )
                )
                continue
            }
            return PlanParse(clarification = "Nao percebi esta parte do pedido: \"$trimmed\".")
        }
        if (steps.size < 2) return PlanParse()
        val timestamp = now()
        val plan = TaskPlan(
            id = idGenerator(),
            request = raw,
            steps = steps,
            createdAt = timestamp,
            updatedAt = timestamp
        )
        return PlanParse(plan = plan)
    }

    private fun makeStep(
        index: Int,
        action: String,
        target: String,
        message: String,
        repeat: Boolean,
        description: String,
        previous: List<PlanStep>,
        requiresConfirmation: Boolean = false,
        maxAttempts: Int = 1,
        app: String = ""
    ): PlanStep = PlanStep(
        id = "s$index",
        order = index,
        action = action,
        target = target,
        message = message,
        app = app,
        repeat = repeat,
        description = description,
        dependsOn = previous.lastOrNull()?.let { listOf(it.id) } ?: emptyList(),
        requiresConfirmation = requiresConfirmation,
        maxAttempts = maxAttempts.coerceIn(1, ExecutionLimits.MAX_STEP_ATTEMPTS)
    )

    private fun splitClauses(text: String): List<String> {
        val separator = Regex(
            "\\s*,\\s*|\\s+e\\s+(?=(?:depois\\s+)?(?:abre|abrir|inicia|iniciar|lanca|lancar|" +
                "procura|procurar|encontra|encontrar|busca|buscar|prepara|preparar|" +
                "escreve|escrever|envia|enviar|manda|mandar|liga|ligar|chama|chamar|" +
                "telefona|telefonar|cria|criar|poe|marca|define|faz)\\b)"
        )
        return text.split(separator).map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun parseOpen(clause: String): String? {
        val m = Regex(
            "^(?:abre|abrir|inicia|iniciar|lanca|lancar|entra no|entra na|vai para o|vai para a|vai ao|vai a)\\s+(.+)$"
        ).matchEntire(clause) ?: return null
        val target = stripArticles(m.groupValues[1])
        return target.ifBlank { null }
    }

    private fun parseFindContact(clause: String): String? {
        val m = Regex(
            "^(?:procura|procurar|encontra|encontrar|busca|buscar)\\s+(?:o\\s+|a\\s+|os\\s+|as\\s+)?(.+)$"
        ).matchEntire(clause) ?: return null
        return stripArticles(m.groupValues[1]).ifBlank { null }
    }

    private fun parseMessage(clause: String): MessageClause? {
        val m = Regex(
            "^(?:prepara|preparar|prepara-me|escreve|escrever|envia|enviar|manda|mandar)\\s+" +
                "(?:uma\\s+|um\\s+)?(?:mensagem|sms)\\s*(.*)$"
        ).matchEntire(clause) ?: return null
        var rest = m.groupValues[1].trim()
        if (rest.isEmpty()) return MessageClause("", "")
        var message = ""
        for (sep in listOf(" a dizer ", " dizendo ", " com o texto ", ":")) {
            val idx = rest.indexOf(sep)
            if (idx >= 0) {
                message = rest.substring(idx + sep.length).trim()
                rest = rest.substring(0, idx).trim()
                break
            }
        }
        if (rest.startsWith("a dizer ")) {
            message = rest.removePrefix("a dizer ").trim()
            rest = ""
        }
        if (rest == "a dizer") {
            rest = ""
        }
        var recipient = rest
        recipient = recipient.replace(
            Regex("^(?:para|ao|a|pro|pra)\\s+(?:o\\s+|a\\s+)?|^(?:o\\s+|a\\s+)"),
            ""
        ).trim()
        return MessageClause(recipient, message)
    }

    private fun parseCall(clause: String): String? {
        val m = Regex(
            "^(?:liga|ligar|chama|chamar|telefona|telefonar)\\s+" +
                "(?:para\\s+|ao\\s+|a\\s+|pro\\s+|pra\\s+)?(?:o\\s+|a\\s+)?(.+)$"
        ).matchEntire(clause) ?: return null
        val target = stripArticles(m.groupValues[1])
        return target.ifBlank { null }
    }

    private fun parseAlarm(clause: String): Pair<String, Boolean>? {
        if (!clause.contains("alarme") && !clause.contains("acorda-me") &&
            !clause.contains("despertador")
        ) return null
        val m = Regex("(\\d{1,2})(?::|h)(\\d{2})").find(clause) ?: return null
        val hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        val repeat = clause.contains("todos os dias") || clause.contains("diariamente")
        return Pair(ActionPolicy.formatAlarmTime(hour, minute), repeat)
    }

    private fun parseTimer(clause: String): String? {
        if (!clause.contains("temporizador")) return null
        val m = Regex("(\\d+)\\s*(segundos?|s|minutos?|min|m|horas?|h)").find(clause) ?: return null
        val amount = m.groupValues[1].toLongOrNull() ?: return null
        val unit = m.groupValues[2]
        val factor = when {
            unit.startsWith("h") -> 3600L
            unit.startsWith("min") || unit == "m" -> 60L
            else -> 1L
        }
        val seconds = amount * factor
        return if (seconds in 1..86_400L) seconds.toString() else null
    }

    private fun stripArticles(value: String): String {
        var text = value.trim()
        for (article in listOf("para o ", "para a ", "o ", "a ", "os ", "as ")) {
            if (text.startsWith(article) && text.length > article.length) {
                text = text.removePrefix(article).trim()
            }
        }
        return text
    }

    private data class MessageClause(val recipient: String, val message: String)

    private fun friendlyNormalize(text: String): String {
        val decomposed = Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
        val plain = decomposed.replace(Regex("\\p{M}+"), "")
        val cleaned = plain.replace(Regex("[^A-Za-z0-9 ,]"), " ")
        return cleaned.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
    }
}

/**
 * Executes a [TaskPlan] one step at a time. It checks dependencies, stops on
 * the first real failure, enforces a per-step time limit and retry limit,
 * never runs a completed step twice, and never resumes a step that was cut
 * short by a process restart.
 */
class KairoPlanRunner(
    private val persistence: PlanPersistence? = null,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    var plan: TaskPlan? = null
        private set
    val executedStepIds = LinkedHashSet<String>()
    val resolved = HashMap<String, String>()

    @Volatile
    private var cancelled = false

    var recoveredInterrupted: Boolean = false
        private set
    var recoveredResumable: Boolean = false
        private set

    init {
        restore()
    }

    fun hasUnfinishedPlan(): Boolean {
        val state = plan?.state ?: return false
        return state == PlanState.RUNNING || state == PlanState.WAITING_AUTHORIZATION
    }

    fun canResume(): Boolean {
        val current = plan ?: return false
        return current.state == PlanState.RUNNING &&
            current.steps.any { it.state == PlanStepState.PENDING }
    }

    fun adopt(newPlan: TaskPlan): TaskPlan {
        plan = newPlan
        executedStepIds.clear()
        resolved.clear()
        cancelled = false
        recoveredInterrupted = false
        recoveredResumable = false
        persist()
        return newPlan
    }

    fun authorizationStep(): PlanStep? {
        val current = plan ?: return null
        if (current.state != PlanState.WAITING_AUTHORIZATION) return null
        val step = current.steps.firstOrNull { it.id == current.currentStepId } ?: return null
        return withResolvedTarget(step)
    }

    fun run(executor: PlanStepExecutor): PlanRunResult {
        val current = plan ?: return PlanRunResult(null, message = "Nao ha tarefa para executar.")
        when (current.state) {
            PlanState.COMPLETED, PlanState.FAILED, PlanState.CANCELLED ->
                return PlanRunResult(current, message = finishMessage(current))
            PlanState.WAITING_AUTHORIZATION ->
                return PlanRunResult(current, authStep = authorizationStep(), message = "A aguardar autorizacao.")
            PlanState.RUNNING -> Unit
        }
        cancelled = false
        val ordered = current.steps.sortedBy { it.order }
        val working = ordered.toMutableList()
        for ((index, step) in working.withIndex()) {
            if (executedStepIds.contains(stepId(step)) || step.state == PlanStepState.COMPLETED) {
                working[index] = step.copy(state = PlanStepState.COMPLETED)
                continue
            }
            if (isCancelled()) return finishCancelled(working)
            val dependency = step.dependsOn.firstOrNull { dep ->
                working.none { it.id == dep && it.state == PlanStepState.COMPLETED }
            }
            if (dependency != null) {
                return fail(
                    working,
                    step.copy(state = PlanStepState.FAILED, error = "dependencia $dependency nao concluida"),
                    "Nao executei '${step.description}': a etapa anterior nao foi concluida."
                )
            }
            if (step.requiresConfirmation) {
                working[index] = step.copy(state = PlanStepState.PENDING)
                val waiting = current.copy(
                    steps = working,
                    state = PlanState.WAITING_AUTHORIZATION,
                    currentStepId = step.id,
                    updatedAt = clock()
                )
                plan = waiting
                persist()
                return PlanRunResult(
                    plan = waiting,
                    authStep = withResolvedTarget(step),
                    message = "Preciso de autorizacao antes de continuar."
                )
            }
            val executed = executeWithRetries(working, index, step, executor)
            if (executed != null) return executed
        }
        val done = current.copy(
            steps = working,
            state = PlanState.COMPLETED,
            currentStepId = "",
            error = "",
            updatedAt = clock()
        )
        plan = done
        persist()
        return PlanRunResult(done, message = "Tarefa concluida.")
    }

    /** Called after the user authorized the step and Android confirmed it. */
    fun completeAuthorization(executor: PlanStepExecutor): PlanRunResult {
        val current = plan ?: return PlanRunResult(null, message = "Nao ha tarefa.")
        if (current.state != PlanState.WAITING_AUTHORIZATION) {
            return PlanRunResult(current, message = "Nao ha autorizacao pendente nesta tarefa.")
        }
        val step = current.steps.firstOrNull { it.id == current.currentStepId }
            ?: return PlanRunResult(current, message = "Etapa pendente nao encontrada.")
        val stepKey = stepId(step)
        if (!executedStepIds.add(stepKey)) {
            return PlanRunResult(current, message = "Essa etapa ja foi executada. Nao repeti.")
        }
        val steps = current.steps.map {
            if (it.id == step.id) {
                it.copy(state = PlanStepState.COMPLETED, attempts = it.attempts + 1, error = "")
            } else {
                it
            }
        }
        plan = current.copy(steps = steps, state = PlanState.RUNNING, currentStepId = "", updatedAt = clock())
        persist()
        return run(executor)
    }

    fun failAuthorization(message: String): PlanRunResult {
        val current = plan ?: return PlanRunResult(null, message = message)
        val step = current.steps.firstOrNull { it.id == current.currentStepId }
        val steps = if (step == null) current.steps else current.steps.map {
            if (it.id == step.id) it.copy(state = PlanStepState.FAILED, error = message) else it
        }
        val failed = current.copy(
            steps = steps,
            state = PlanState.FAILED,
            error = message.ifBlank { "autorizacao recusada" },
            updatedAt = clock()
        )
        plan = failed
        persist()
        return PlanRunResult(failed, message = failed.error)
    }

    fun cancel(): PlanRunResult {
        val current = plan ?: return PlanRunResult(null, message = "Nao ha tarefa para cancelar.")
        if (current.state == PlanState.COMPLETED || current.state == PlanState.CANCELLED) {
            return PlanRunResult(current, message = "Essa tarefa ja terminou.")
        }
        cancelled = true
        val steps = current.steps.map {
            if (it.state == PlanStepState.PENDING || it.state == PlanStepState.RUNNING) {
                it.copy(state = PlanStepState.CANCELLED)
            } else {
                it
            }
        }
        val stopped = current.copy(
            steps = steps,
            state = PlanState.CANCELLED,
            error = "cancelada pelo utilizador",
            updatedAt = clock()
        )
        plan = stopped
        persist()
        return PlanRunResult(stopped, message = "Tarefa cancelada. Nao continuei.")
    }

    fun clear() {
        plan = null
        executedStepIds.clear()
        resolved.clear()
        cancelled = false
        persistence?.clear()
    }

    private fun executeWithRetries(
        working: MutableList<PlanStep>,
        index: Int,
        step: PlanStep,
        executor: PlanStepExecutor
    ): PlanRunResult? {
        val current = plan ?: return null
        val readOnly = step.action == "RESOLVE_CONTACT"
        val attempts = if (readOnly) step.maxAttempts.coerceIn(1, ExecutionLimits.MAX_STEP_ATTEMPTS) else 1
        var lastError = ""
        for (attempt in 1..attempts) {
            if (isCancelled()) return finishCancelled(working)
            val running = step.copy(
                state = PlanStepState.RUNNING,
                attempts = attempt,
                error = ""
            )
            working[index] = running
            plan = current.copy(
                steps = working.toList(),
                currentStepId = running.id,
                updatedAt = clock()
            )
            persist()
            val started = clock()
            val result = try {
                executor.execute(withResolvedTarget(running), object : PlanControl {
                    override fun isCancelled(): Boolean = this@KairoPlanRunner.isCancelled()
                })
            } catch (e: Exception) {
                StepResult(false, message = e.message ?: "erro inesperado")
            }
            val elapsed = clock() - started
            if (isCancelled()) {
                working[index] = running.copy(state = PlanStepState.CANCELLED, error = "cancelada")
                return finishCancelled(working)
            }
            if (elapsed > running.timeoutMs) {
                lastError = "tempo limite excedido"
            } else if (result.success) {
                val key = stepId(running)
                if (!executedStepIds.add(key)) {
                    return fail(
                        working,
                        running.copy(state = PlanStepState.COMPLETED),
                        "A etapa '${running.description}' ja estava concluida. Nao repeti."
                    )
                }
                if (running.action == "RESOLVE_CONTACT" && result.value.isNotBlank()) {
                    resolved[ActionPolicy.normalize(running.target)] = result.value
                    resolved[running.target] = result.value
                }
                working[index] = running.copy(
                    state = PlanStepState.COMPLETED,
                    error = ""
                )
                plan = current.copy(steps = working.toList(), currentStepId = "", updatedAt = clock())
                persist()
                return null
            } else {
                lastError = result.message.ifBlank { "a etapa falhou" }
            }
        }
        return fail(
            working,
            step.copy(
                state = PlanStepState.FAILED,
                attempts = attempts,
                error = lastError
            ),
            "Falhou na etapa '${step.description}': $lastError. Nao continuei."
        )
    }

    private fun withResolvedTarget(step: PlanStep): PlanStep {
        if (step.action != "PREPARE_MESSAGE" && step.action != "CALL") return step
        val value = resolved[ActionPolicy.normalize(step.target)] ?: resolved[step.target]
        return if (value.isNullOrBlank()) step else step.copy(target = value)
    }

    private fun fail(working: MutableList<PlanStep>, failedStep: PlanStep, message: String): PlanRunResult {
        val index = working.indexOfFirst { it.id == failedStep.id }
        if (index >= 0) working[index] = failedStep
        val current = plan
        val stopped = (current ?: return PlanRunResult(null, message = message)).copy(
            steps = working.toList(),
            state = PlanState.FAILED,
            currentStepId = "",
            error = message,
            updatedAt = clock()
        )
        plan = stopped
        persist()
        return PlanRunResult(stopped, message = message)
    }

    private fun finishCancelled(working: List<PlanStep>): PlanRunResult {
        val current = plan
        val stopped = (current ?: return PlanRunResult(null, message = "Tarefa cancelada.")).copy(
            steps = working.map {
                if (it.state == PlanStepState.RUNNING || it.state == PlanStepState.PENDING) {
                    it.copy(state = PlanStepState.CANCELLED)
                } else {
                    it
                }
            },
            state = PlanState.CANCELLED,
            currentStepId = "",
            error = "cancelada pelo utilizador",
            updatedAt = clock()
        )
        plan = stopped
        persist()
        return PlanRunResult(stopped, message = "Tarefa cancelada. Parei onde estava.")
    }

    private fun finishMessage(plan: TaskPlan): String = when (plan.state) {
        PlanState.COMPLETED -> "Tarefa concluida."
        PlanState.FAILED -> plan.error.ifBlank { "A tarefa falhou." }
        PlanState.CANCELLED -> "Tarefa cancelada."
        PlanState.WAITING_AUTHORIZATION -> "A aguardar autorizacao."
        PlanState.RUNNING -> ""
    }

    private fun stepId(step: PlanStep): String = "${plan?.id ?: "plan"}:${step.id}"

    private fun isCancelled(): Boolean = cancelled

    private fun persist() {
        val current = plan ?: return
        persistence?.save(
            PlanSnapshot(
                plan = current,
                executedStepIds = executedStepIds.toList(),
                resolved = HashMap(resolved)
            )
        )
    }

    private fun restore() {
        val snapshot = persistence?.load() ?: return
        executedStepIds.clear()
        executedStepIds.addAll(snapshot.executedStepIds)
        resolved.clear()
        resolved.putAll(snapshot.resolved)
        var restored = snapshot.plan
        when (restored.state) {
            PlanState.RUNNING -> {
                val runningStep = restored.steps.firstOrNull { it.state == PlanStepState.RUNNING }
                if (runningStep != null) {
                    // The process died during this step. Never repeat it.
                    val steps = restored.steps.map {
                        if (it.id == runningStep.id) {
                            it.copy(
                                state = PlanStepState.FAILED,
                                error = "interrompida pelo reinicio do processo"
                            )
                        } else {
                            it
                        }
                    }
                    restored = restored.copy(
                        steps = steps,
                        state = PlanState.FAILED,
                        currentStepId = "",
                        error = "A tarefa foi interrompida durante '${runningStep.description}'. Nao repeti essa etapa.",
                        updatedAt = clock()
                    )
                    recoveredInterrupted = true
                } else if (restored.steps.any { it.state == PlanStepState.PENDING }) {
                    recoveredResumable = true
                }
            }
            PlanState.WAITING_AUTHORIZATION -> {
                val step = restored.steps.firstOrNull { it.id == restored.currentStepId }
                if (step == null || step.state == PlanStepState.RUNNING) {
                    restored = restored.copy(
                        state = PlanState.FAILED,
                        currentStepId = "",
                        error = "A autorizacao da tarefa foi interrompida. Nao repeti a etapa.",
                        updatedAt = clock()
                    )
                    recoveredInterrupted = true
                }
            }
            else -> Unit
        }
        plan = restored
        persist()
    }
}
