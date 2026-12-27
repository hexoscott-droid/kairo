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

    companion object {
        private const val PREFS = "kairo_api_settings"
        private const val KEY_BASE_URL = "base_url"
    }
}
