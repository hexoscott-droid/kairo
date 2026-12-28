package com.kairo.android.server

import android.content.Context

/** Resultado da ultima verificacao real do servidor (nunca "online" sem teste). */
data class CheckSnapshot(val ok: Boolean, val latencyMs: Long, val atMillis: Long)

/**
 * Endereco e token da VPS KAIRO.
 * O endereco fica em SharedPreferences; o token fica cifrado (SecretStore).
 * Nada disto entra no codigo, no Gradle ou no APK.
 */
class ServerSettings(private val context: Context) {

    private val prefs = context.getSharedPreferences("kairo_server", Context.MODE_PRIVATE)
    private val tokenStore = SecretStore(context, TOKEN_ALIAS, TOKEN_FILE)

    fun url(): String = prefs.getString(KEY_URL, "") ?: ""

    fun saveUrl(value: String) {
        prefs.edit().putString(KEY_URL, value.trim().trimEnd('/')).apply()
    }

    fun hasToken(): Boolean = tokenStore.exists()

    /** Token em claro, apenas para o cliente HTTP. Nunca mostrar na interface. */
    fun token(): String = tokenStore.get() ?: ""

    /** Token em branco apaga o token guardado. */
    fun saveToken(value: String) {
        if (value.isBlank()) tokenStore.clear() else tokenStore.put(value.trim())
    }

    fun isConfigured(): Boolean = url().isNotBlank() && hasToken()

    fun recordCheck(ok: Boolean, latencyMs: Long) {
        prefs.edit()
            .putBoolean(KEY_LAST_OK, ok)
            .putLong(KEY_LAST_LATENCY, latencyMs)
            .putLong(KEY_LAST_AT, System.currentTimeMillis())
            .putBoolean(KEY_HAS_CHECK, true)
            .apply()
    }

    fun lastCheck(): CheckSnapshot? {
        if (!prefs.getBoolean(KEY_HAS_CHECK, false)) return null
        return CheckSnapshot(
            ok = prefs.getBoolean(KEY_LAST_OK, false),
            latencyMs = prefs.getLong(KEY_LAST_LATENCY, 0L),
            atMillis = prefs.getLong(KEY_LAST_AT, 0L)
        )
    }

    companion object {
        const val TOKEN_ALIAS = "kairo_server_token_key"
        const val TOKEN_FILE = "server_token.enc"
        private const val KEY_URL = "url"
        private const val KEY_LAST_OK = "last_ok"
        private const val KEY_LAST_LATENCY = "last_latency"
        private const val KEY_LAST_AT = "last_at"
        private const val KEY_HAS_CHECK = "has_check"
    }
}
