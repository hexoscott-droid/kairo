package com.kairo.android.control

import java.text.Normalizer
import java.util.Locale

/**
 * Fixed allow-list of actions the AI or the local brain may request.
 * The model can never run Kotlin, shell commands, or arbitrary actions.
 */
object ActionPolicy {
    val ALLOWED: Set<String> = setOf(
        "OPEN_APP",
        "CALL",
        "GET_TIME",
        "GET_DATE",
        "GET_BATTERY",
        "READ_SCREEN",
        "READ_NOTIFICATIONS",
        "GO_BACK",
        "GO_HOME",
        "PREPARE_MESSAGE",
        "SET_ALARM",
        "LIST_ALARMS",
        "ALARM_REMAINING",
        "CANCEL_ALARM",
        "REPEAT_ALARM"
    )

    val CONFIRMATION_REQUIRED: Set<String> = setOf(
        "CALL",
        "PREPARE_MESSAGE",
        "SET_ALARM",
        "CANCEL_ALARM",
        "REPEAT_ALARM"
    )

    fun isAllowed(action: String): Boolean = action in ALLOWED

    fun requiresConfirmation(action: String): Boolean = action in CONFIRMATION_REQUIRED

    /** Lowercase text without accents and with single spaces. */
    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
        val plain = decomposed.replace(Regex("\\p{M}+"), "")
        return plain.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
    }

    fun isYes(text: String): Boolean = normalize(text) in setOf(
        "sim", "confirmo", "confirma", "confirmar", "ok", "vai", "forca", "podes", "faz"
    )

    fun isNo(text: String): Boolean = normalize(text) in setOf(
        "nao", "cancela", "cancelar", "para", "parar", "stop", "desiste"
    )

    fun isEndSessionCommand(text: String): Boolean = normalize(text) in setOf(
        "terminar sessao",
        "termina sessao",
        "termina a sessao",
        "terminar a sessao",
        "encerrar sessao",
        "encerra sessao",
        "encerra a sessao",
        "encerrar a sessao",
        "fim da sessao",
        "sair da sessao",
        "sair do kairo",
        "desliga o kairo",
        "desliga-te",
        "adeus kairo"
    )

    /**
     * Parse HH:mm. Returns null for invalid hours/minutes so an alarm is
     * never created with invented values.
     */
    fun parseAlarmTime(value: String): Pair<Int, Int>? {
        val match = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(value.trim()) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return Pair(hour, minute)
    }

    fun formatAlarmTime(hour: Int, minute: Int): String =
        String.format(Locale.ROOT, "%02d:%02d", hour, minute)
}
