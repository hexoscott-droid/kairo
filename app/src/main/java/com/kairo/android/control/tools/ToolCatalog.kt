package com.kairo.android.control.tools

import com.kairo.android.control.ActionPolicy
import com.kairo.android.control.StructuredIntent
import com.kairo.android.security.ExecutionLimits
import com.kairo.android.security.PromptInjectionGuard

enum class ToolRisk { LOW, MEDIUM, HIGH }

data class ToolParameter(
    val name: String,
    val type: String,
    val required: Boolean,
    val description: String
)

data class ToolSpec(
    val name: String,
    val description: String,
    val parameters: List<ToolParameter>,
    val requiredPermissions: List<String>,
    val risk: ToolRisk,
    val requiresConfirmation: Boolean,
    /** Android operation executed by the engine, or null for app-level tools. */
    val intentAction: String?
)

/** Structured call selected by the AI. It is never code and never free text. */
data class ToolCall(
    val name: String,
    val arguments: Map<String, String> = emptyMap()
)

object ToolCatalog {
    private fun none() = emptyList<ToolParameter>()

    private val tools: List<ToolSpec> = listOf(
        spec("OPEN_APP", "Abre uma aplicacao instalada.", listOf(
            param("app", "string", true, "Nome, alias ou pacote da aplicacao")
        ), emptyList(), ToolRisk.MEDIUM, false),
        spec("RESOLVE_CONTACT", "Procura um contacto real e devolve o numero.", listOf(
            param("name", "string", true, "Nome do contacto")
        ), listOf("READ_CONTACTS"), ToolRisk.LOW, false, intentAction = null),
        spec("CALL", "Faz uma chamada para um contacto ou numero.", listOf(
            param("recipient", "string", true, "Nome ou numero")
        ), listOf("CALL_PHONE"), ToolRisk.HIGH, true),
        spec("PREPARE_MESSAGE", "Prepara uma mensagem no telemovel sem a enviar.", listOf(
            param("recipient", "string", true, "Nome ou numero"),
            param("message", "string", true, "Texto da mensagem")
        ), listOf("READ_CONTACTS"), ToolRisk.HIGH, true),
        spec("GET_SIM_INFO", "Mostra os SIM ativos e operadores.", none(),
            listOf("READ_PHONE_STATE"), ToolRisk.LOW, false),
        spec("SET_ALARM", "Cria um alarme.", listOf(
            param("time", "time", true, "Hora no formato HH:mm"),
            param("repeat", "boolean", false, "Repetir todos os dias")
        ), emptyList(), ToolRisk.HIGH, true),
        spec("LIST_ALARMS", "Lista os alarmes criados pelo KAIRO.", none(),
            emptyList(), ToolRisk.LOW, false),
        spec("ALARM_REMAINING", "Diz quanto falta para um alarme.", listOf(
            param("target", "string", true, "proximo ou HH:mm")
        ), emptyList(), ToolRisk.LOW, false),
        spec("CANCEL_ALARM", "Cancela um alarme do KAIRO.", listOf(
            param("target", "string", false, "proximo, todos ou HH:mm")
        ), emptyList(), ToolRisk.HIGH, true),
        spec("SET_TIMER", "Cria um temporizador.", listOf(
            param("seconds", "seconds", true, "Duracao em segundos")
        ), emptyList(), ToolRisk.HIGH, true),
        spec("LIST_TIMERS", "Lista temporizadores ativos.", none(),
            emptyList(), ToolRisk.LOW, false),
        spec("CANCEL_TIMER", "Cancela um temporizador.", listOf(
            param("target", "string", false, "Numero ou proximo")
        ), emptyList(), ToolRisk.HIGH, true),
        spec("LIST_CALENDAR_EVENTS", "Le os proximos compromissos do calendario.", listOf(
            param("range", "calendar_range", false, "hoje, semana ou proximos")
        ), listOf("READ_CALENDAR"), ToolRisk.LOW, false),
        spec("MEDIA_PLAY", "Continua a musica.", none(), emptyList(), ToolRisk.MEDIUM, false),
        spec("MEDIA_PAUSE", "Pausa a musica.", none(), emptyList(), ToolRisk.MEDIUM, false),
        spec("MEDIA_NEXT", "Passa para a proxima faixa.", none(), emptyList(), ToolRisk.MEDIUM, false),
        spec("MEDIA_PREVIOUS", "Volta a faixa anterior.", none(), emptyList(), ToolRisk.MEDIUM, false),
        spec("READ_NOTIFICATIONS", "Le as notificacoes autorizadas.", none(),
            listOf("NOTIFICATION_ACCESS"), ToolRisk.LOW, false),
        spec("OPEN_SETTINGS", "Abre um ecra de definicoes do Android.", listOf(
            param("target", "string", true, "wifi, bluetooth, som, bateria, etc.")
        ), emptyList(), ToolRisk.MEDIUM, false),
        spec("SET_VOLUME", "Ajusta o volume de multimédia.", listOf(
            param("level", "volume", true, "aumentar, baixar, silenciar, maximo ou 0-100")
        ), emptyList(), ToolRisk.MEDIUM, false),
        spec("GET_VOLUME", "Diz o volume actual.", none(), emptyList(), ToolRisk.LOW, false),
        spec("READ_SCREEN", "Le o ecra actual quando o utilizador pede.", none(),
            listOf("ACCESSIBILITY"), ToolRisk.LOW, false),
        spec("GO_BACK", "Volta atras no Android.", none(),
            listOf("ACCESSIBILITY"), ToolRisk.MEDIUM, false),
        spec("GO_HOME", "Volta ao ecra principal.", none(),
            listOf("ACCESSIBILITY"), ToolRisk.MEDIUM, false),
        spec("GET_TIME", "Diz as horas.", none(), emptyList(), ToolRisk.LOW, false),
        spec("GET_DATE", "Diz a data de hoje.", none(), emptyList(), ToolRisk.LOW, false),
        spec("GET_BATTERY", "Diz a bateria.", none(), emptyList(), ToolRisk.LOW, false),
        spec("GET_CONNECTIVITY", "Diz o estado da rede.", none(), emptyList(), ToolRisk.LOW, false),
        spec("WEB_SEARCH", "Abre o navegador com uma pesquisa.", listOf(
            param("query", "string", true, "Texto a pesquisar")
        ), emptyList(), ToolRisk.MEDIUM, false),
        spec("LIST_TASKS", "Lista tarefas e rotinas do KAIRO.", none(),
            emptyList(), ToolRisk.LOW, false, intentAction = null),
        spec("CANCEL_TASK", "Cancela a tarefa em curso.", listOf(
            param("task_id", "string", false, "Identificador da tarefa")
        ), emptyList(), ToolRisk.LOW, false, intentAction = null)
    )

    val all: List<ToolSpec> get() = tools

    /** Tools that a paired phone may request remotely (information only). */
    val remoteAllowed: Set<String> = setOf(
        "GET_TIME", "GET_DATE", "GET_BATTERY", "GET_CONNECTIVITY",
        "LIST_ALARMS", "LIST_TIMERS", "GET_VOLUME", "READ_NOTIFICATIONS"
    )

    fun find(name: String): ToolSpec? = tools.firstOrNull { it.name == name }

    fun names(): List<String> = tools.map { it.name }

    fun requiresConfirmation(name: String): Boolean = find(name)?.requiresConfirmation ?: true

    fun riskOf(name: String): ToolRisk = find(name)?.risk ?: ToolRisk.HIGH

    /** Returns null when the call is valid, or a short reason. */
    fun validate(call: ToolCall): String? {
        val spec = find(call.name) ?: return "ferramenta nao permitida: ${call.name}"
        if (call.arguments.size > ExecutionLimits.MAX_TOOL_ARGUMENTS) {
            return "demasiados argumentos"
        }
        val allowedKeys = spec.parameters.map { it.name }.toSet()
        for ((key, value) in call.arguments) {
            if (key !in allowedKeys) return "argumento desconhecido: $key"
            if (value.length > ExecutionLimits.MAX_TOOL_VALUE_CHARS) {
                return "argumento demasiado longo: $key"
            }
            if (value.any { it.code < 32 && it != '\n' && it != '\t' }) {
                return "argumento invalido: $key"
            }
            if (PromptInjectionGuard.containsInjection(value)) {
                return "o pedido contem instrucoes que nao posso seguir"
            }
        }
        for (param in spec.parameters) {
            val value = call.arguments[param.name]
            if (param.required && value.isNullOrBlank()) {
                return "falta o parametro ${param.name}"
            }
            if (value.isNullOrBlank()) continue
            val problem = validateValue(param, value)
            if (problem != null) return problem
        }
        val action = spec.intentAction
        if (action != null && !ActionPolicy.isAllowed(action)) {
            return "operacao nao permitida: $action"
        }
        return null
    }

    /** Convert an allowed tool call to the engine's structured intent. */
    fun toIntent(call: ToolCall): StructuredIntent? {
        if (validate(call) != null) return null
        val spec = find(call.name) ?: return null
        val action = spec.intentAction ?: return null
        val args = call.arguments
        val target = when (call.name) {
            "OPEN_APP" -> args["app"].orEmpty()
            "CALL", "PREPARE_MESSAGE" -> args["recipient"].orEmpty()
            "SET_ALARM" -> args["time"].orEmpty()
            "ALARM_REMAINING", "CANCEL_ALARM", "CANCEL_TIMER" ->
                args["target"].orEmpty().ifBlank { "proximo" }
            "SET_TIMER" -> args["seconds"].orEmpty()
            "LIST_CALENDAR_EVENTS" -> args["range"].orEmpty().ifBlank { "proximos" }
            "OPEN_SETTINGS" -> args["target"].orEmpty()
            "SET_VOLUME" -> args["level"].orEmpty()
            "WEB_SEARCH" -> args["query"].orEmpty()
            else -> ""
        }
        val repeat = call.name == "SET_ALARM" &&
            (args["repeat"]?.lowercase() in setOf("true", "sim", "1"))
        return StructuredIntent(
            action = action,
            target = target,
            message = if (call.name == "PREPARE_MESSAGE") args["message"].orEmpty() else "",
            repeat = repeat,
            requiresConfirmation = spec.requiresConfirmation || ActionPolicy.requiresConfirmation(action),
            source = "ai_tool"
        )
    }

    private fun validateValue(param: ToolParameter, value: String): String? {
        val trimmed = value.trim()
        return when (param.type) {
            "string" -> if (trimmed.isEmpty()) "valor vazio: ${param.name}" else null
            "time" -> if (ActionPolicy.parseAlarmTime(trimmed) == null) {
                "hora invalida: $trimmed"
            } else {
                null
            }
            "seconds" -> {
                val seconds = trimmed.toLongOrNull()
                if (seconds == null || seconds !in 1..86_400L) "duracao invalida" else null
            }
            "boolean" -> if (trimmed.lowercase() !in setOf("true", "false", "sim", "nao", "1", "0")) {
                "valor booleano invalido"
            } else {
                null
            }
            "calendar_range" -> if (trimmed.lowercase() !in setOf("hoje", "semana", "proximos")) {
                "intervalo invalido"
            } else {
                null
            }
            "volume" -> {
                val norm = ActionPolicy.normalize(trimmed)
                val valid = norm in setOf(
                    "aumentar", "subir", "baixar", "diminuir", "silenciar", "mudo",
                    "maximo", "normal", "tocar"
                ) || norm.toIntOrNull()?.let { it in 0..100 } == true
                if (valid) null else "volume invalido"
            }
            else -> "tipo de parametro desconhecido"
        }
    }

    private fun spec(
        name: String,
        description: String,
        parameters: List<ToolParameter>,
        permissions: List<String>,
        risk: ToolRisk,
        requiresConfirmation: Boolean,
        intentAction: String? = name
    ) = ToolSpec(name, description, parameters, permissions, risk, requiresConfirmation, intentAction)

    private fun param(name: String, type: String, required: Boolean, description: String) =
        ToolParameter(name, type, required, description)
}
