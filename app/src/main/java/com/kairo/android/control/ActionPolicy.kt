package com.kairo.android.control

import java.text.Normalizer
import java.util.Locale

enum class Confirmation {
    YES,
    NO,
    NONE
}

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
        "GET_ALARM_STATUS",
        "ALARM_REMAINING",
        "CANCEL_ALARM",
        "REPEAT_ALARM",
        "SET_TIMER",
        "LIST_TIMERS",
        "CANCEL_TIMER",
        "GET_SIM_INFO",
        "OPEN_SETTINGS",
        "SET_VOLUME",
        "GET_VOLUME",
        "MEDIA_PLAY",
        "MEDIA_PAUSE",
        "MEDIA_NEXT",
        "MEDIA_PREVIOUS",
        "GET_CONNECTIVITY",
        "LIST_CALENDAR_EVENTS",
        "WEB_SEARCH"
    )

    val CONFIRMATION_REQUIRED: Set<String> = setOf(
        "CALL",
        "PREPARE_MESSAGE",
        "SET_ALARM",
        "CANCEL_ALARM",
        "REPEAT_ALARM",
        "SET_TIMER",
        "CANCEL_TIMER"
    )

    private val YES_PHRASES = setOf(
        "sim",
        "sim por favor",
        "sim faz",
        "sim pode",
        "sim pode fazer",
        "sim confirmo",
        "pode fazer",
        "podes fazer",
        "pode",
        "podes",
        "esta bem",
        "ta bem",
        "esta bom",
        "tudo bem",
        "ok",
        "okay",
        "confirmo",
        "confirma",
        "confirmar",
        "claro",
        "claro que sim",
        "com certeza",
        "certeza",
        "faz isso",
        "faca isso",
        "faz",
        "forca",
        "vai",
        "isso",
        "isso mesmo"
    )

    private val NO_PHRASES = setOf(
        "nao",
        "nao quero",
        "nao obrigado",
        "nao obrigada",
        "nao faz",
        "nao faca",
        "nao pode",
        "nao precisa",
        "cancela",
        "cancelar",
        "cancela isso",
        "deixa estar",
        "deixa",
        "deixa para la",
        "para",
        "parar",
        "stop",
        "desiste",
        "desistir",
        "nem pensar"
    )

    fun isAllowed(action: String): Boolean = action in ALLOWED

    fun requiresConfirmation(action: String): Boolean = action in CONFIRMATION_REQUIRED

    /** Lowercase text without accents, punctuation or repeated spaces. */
    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
        val plain = decomposed.replace(Regex("\\p{M}+"), "")
        val noPunctuation = plain.replace(Regex("[^A-Za-z0-9 ]"), " ")
        return noPunctuation.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
    }

    /** Natural yes/no answers, tolerant of punctuation and accents. */
    fun classifyConfirmation(text: String): Confirmation {
        val phrase = normalize(text)
        if (phrase.isEmpty()) return Confirmation.NONE
        if (phrase in YES_PHRASES) return Confirmation.YES
        if (phrase in NO_PHRASES) return Confirmation.NO
        return Confirmation.NONE
    }

    fun isYes(text: String): Boolean = classifyConfirmation(text) == Confirmation.YES

    fun isNo(text: String): Boolean = classifyConfirmation(text) == Confirmation.NO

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
        "desliga te",
        "adeus kairo"
    )

    fun isRepeatCommand(text: String): Boolean = normalize(text) in setOf(
        "repete",
        "repetir",
        "repete isso",
        "repete a resposta",
        "repete a ultima resposta",
        "podes repetir",
        "pode repetir",
        "outra vez",
        "diz outra vez",
        "diz de novo"
    )

    fun isStopSpeakingCommand(text: String): Boolean = normalize(text) in setOf(
        "para de falar",
        "para de falar kairo",
        "calma",
        "silencio",
        "silencia te",
        "basta",
        "chega"
    )

    fun isContinueCommand(text: String): Boolean = normalize(text) in setOf(
        "continua",
        "continuar",
        "continua a falar",
        "continua a responder",
        "podes continuar",
        "pode continuar",
        "continue"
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
