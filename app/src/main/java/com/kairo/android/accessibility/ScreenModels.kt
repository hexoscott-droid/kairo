package com.kairo.android.accessibility

import java.text.Normalizer
import java.util.Locale

/**
 * Filter for content that must never be sent to the model or read aloud.
 * Passwords, PINs, OTP codes and card/bank data are excluded.
 */
object SensitiveTextFilter {
    private val sensitiveTerms = listOf(
        "password",
        "passcode",
        "senha",
        "palavra-passe",
        "pin",
        "otp",
        "codigo de verificacao",
        "codigo de seguranca",
        "codigo de autenticacao",
        "cvv",
        "iban",
        "cartao de credito",
        "cartao de debito",
        "numero do cartao",
        "token",
        "chave de acesso"
    )

    private fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
    }

    fun isSensitive(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        val text = normalize(value)
        return sensitiveTerms.any { term ->
            Regex("(^|[^a-z0-9])" + Regex.escape(term) + "([^a-z0-9]|$)").containsMatchIn(text)
        }
    }

    fun clean(value: String?, maxLength: Int = 100): String? {
        if (value.isNullOrBlank()) return null
        if (isSensitive(value)) return null
        val text = value.replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty()) return null
        return if (text.length <= maxLength) text else text.take(maxLength).trimEnd() + "..."
    }
}

data class ScreenElement(
    val kind: String,
    val label: String,
    val clickable: Boolean,
    val editable: Boolean,
    val bounds: String
)

data class ScreenSnapshot(
    val packageName: String,
    val appLabel: String,
    val title: String,
    val elements: List<ScreenElement>,
    val capturedAt: Long
)
