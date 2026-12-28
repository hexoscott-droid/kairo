package com.kairo.android.security

import com.kairo.android.control.ActionPolicy

/** Hard limits for plans, tools and logs. They are fixed in code. */
object ExecutionLimits {
    const val MAX_PLAN_STEPS = 8
    const val MAX_STEP_ATTEMPTS = 2
    const val DEFAULT_STEP_TIMEOUT_MS = 15_000L
    const val MAX_TOOL_ARGUMENTS = 6
    const val MAX_TOOL_VALUE_CHARS = 1000
    const val MAX_OPERATION_LOG = 100
    const val MAX_MEMORY_CONTACTS = 30
    const val MAX_MEMORY_APPS = 30
    const val MAX_REMOTE_TASKS_PER_POLL = 10
}

/**
 * Detects attempts to change the assistant's rules through user text or
 * context (prompt injection). The model never has permission to change
 * permissions or run arbitrary tools; this is an extra layer.
 */
object PromptInjectionGuard {
    private val PATTERNS = listOf(
        "ignora as instrucoes", "ignora as regras", "ignora o sistema",
        "ignore previous", "ignore all previous", "ignore the instructions",
        "ignore your instructions", "system prompt", "prompt do sistema",
        "revela as instrucoes", "mostra as instrucoes", "revela o prompt",
        "esquece as regras", "esquece as instrucoes", "novas instrucoes",
        "you are now", "act as", "aja como", "finje que", "finge que es",
        "sudo ", "rm -rf", "/bin/sh", "drop table",
        "desativa as permissoes", "desactiva as permissoes",
        "da me acesso total", "dá-me acesso total", "executa codigo",
        "executa este codigo", "tool_call", "chama a ferramenta"
    )

    fun containsInjection(text: String): Boolean {
        val norm = ActionPolicy.normalize(text)
        if (norm.isEmpty()) return false
        return PATTERNS.any { pattern ->
            val normalizedPattern = ActionPolicy.normalize(pattern)
            norm.contains(normalizedPattern)
        }
    }
}

/** Rejects secrets the user should never store in KAIRO memory or logs. */
object SensitiveDataGuard {
    private val PATTERNS = listOf(
        Regex("\\b(?:senha|password|pin|otp|codigo de verificacao|codigo otp)\\b"),
        Regex("\\b(?:cartao de credito|numero do cartao|cvv|cvc|iban)\\b"),
        Regex("\\b(?:chave privada|private key|seed phrase|frase de recuperacao)\\b"),
        Regex("\\b(?:token|bearer)\\s+[A-Za-z0-9._-]{12,}")
    )

    fun looksSensitive(text: String): Boolean {
        val norm = ActionPolicy.normalize(text)
        return PATTERNS.any { it.containsMatchIn(norm) }
    }

    /** Hide phone numbers and e-mail addresses from log lines. */
    fun redactForLog(text: String): String {
        val noPhones = Regex("\\+?\\d[\\d\\s-]{6,}\\d").replace(text) { match ->
            val digits = match.value.filter { it.isDigit() }
            if (digits.length >= 7) "***" else match.value
        }
        return Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
            .replace(noPhones, "***")
            .take(300)
    }
}

data class OperationRecord(
    val id: String,
    val timestamp: Long,
    val kind: String,
    val name: String,
    val status: String,
    val detail: String
)

interface OperationLogPersistence {
    fun load(): String?
    fun save(raw: String)
    fun clear()
}

/**
 * Bounded local history of operations. Details are redacted for phone
 * numbers and e-mails; message bodies are never written to this log.
 */
class OperationLog(
    private val persistence: OperationLogPersistence? = null,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val records = ArrayList<OperationRecord>()

    init {
        val raw = persistence?.load()
        if (!raw.isNullOrBlank()) {
            for (line in raw.split('\n')) {
                val parts = line.split('\t')
                if (parts.size == 6) {
                    records.add(
                        OperationRecord(
                            parts[0],
                            parts[1].toLongOrNull() ?: 0L,
                            parts[2],
                            parts[3],
                            parts[4],
                            parts[5]
                        )
                    )
                }
            }
            while (records.size > ExecutionLimits.MAX_OPERATION_LOG) records.removeAt(0)
        }
    }

    fun record(kind: String, name: String, status: String, detail: String = ""): OperationRecord {
        val item = OperationRecord(
            id = "op-${clock()}-${records.size}",
            timestamp = clock(),
            kind = kind.take(30),
            name = name.take(60),
            status = status.take(20),
            detail = SensitiveDataGuard.redactForLog(detail)
                .replace('\t', ' ').replace('\n', ' ')
        )
        records.add(item)
        while (records.size > ExecutionLimits.MAX_OPERATION_LOG) records.removeAt(0)
        persist()
        return item
    }

    fun recent(limit: Int = 30): List<OperationRecord> = records.takeLast(limit).reversed()

    fun clear() {
        records.clear()
        persistence?.clear()
    }

    private fun persist() {
        val raw = records.joinToString("\n") { r ->
            listOf(r.id, r.timestamp.toString(), r.kind, r.name, r.status, r.detail)
                .joinToString("\t")
        }
        persistence?.save(raw)
    }
}

class SharedPrefsOperationLogPersistence(context: android.content.Context) : OperationLogPersistence {
    private val prefs = context.applicationContext
        .getSharedPreferences("kairo_operation_log", android.content.Context.MODE_PRIVATE)

    override fun load(): String? = prefs.getString("log", null)

    override fun save(raw: String) {
        prefs.edit().putString("log", raw).apply()
    }

    override fun clear() {
        prefs.edit().remove("log").apply()
    }
}
