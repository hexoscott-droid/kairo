package com.kairo.android.api

import android.content.Context
import com.kairo.android.BuildConfig

/**
 * Non-secret API settings. The base URL is configurable at build time with
 * -PKAIRO_API_URL=https://... and can be changed by the user in the app.
 */
class ApiSettings(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun baseUrl(): String {
        val saved = prefs.getString(KEY_BASE_URL, null)
        val value = if (saved.isNullOrBlank()) BuildConfig.KAIRO_API_URL else saved
        return value.trim().trimEnd('/')
    }

    fun saveBaseUrl(url: String) {
        prefs.edit().putString(KEY_BASE_URL, url.trim().trimEnd('/')).apply()
    }

    fun clearBaseUrl() {
        prefs.edit().remove(KEY_BASE_URL).apply()
    }

    fun mode(): ApiMode {
        val saved = prefs.getString(KEY_MODE, null)
        return if (saved == ApiMode.SIMPLE.name) ApiMode.SIMPLE else ApiMode.V1
    }

    fun saveMode(mode: ApiMode) {
        prefs.edit().putString(KEY_MODE, mode.name).apply()
    }

    fun clearMode() {
        prefs.edit().remove(KEY_MODE).apply()
    }

    /** Configurable network timeouts; invalid values fall back to defaults. */
    fun connectTimeoutMs(): Int =
        prefs.getInt(KEY_CONNECT_TIMEOUT, DEFAULT_CONNECT_TIMEOUT_MS)
            .coerceIn(1_000, 30_000)

    fun readTimeoutMs(): Int =
        prefs.getInt(KEY_READ_TIMEOUT, DEFAULT_READ_TIMEOUT_MS)
            .coerceIn(5_000, 180_000)

    fun saveTimeouts(connectMs: Int, readMs: Int) {
        prefs.edit()
            .putInt(KEY_CONNECT_TIMEOUT, connectMs.coerceIn(1_000, 30_000))
            .putInt(KEY_READ_TIMEOUT, readMs.coerceIn(5_000, 180_000))
            .apply()
    }

    companion object {
        private const val PREFS = "kairo_api_settings"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_MODE = "api_mode"
        private const val KEY_CONNECT_TIMEOUT = "connect_timeout_ms"
        private const val KEY_READ_TIMEOUT = "read_timeout_ms"
        const val DEFAULT_CONNECT_TIMEOUT_MS = 10_000
        const val DEFAULT_READ_TIMEOUT_MS = 90_000
    }
}
