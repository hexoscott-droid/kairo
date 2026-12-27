package com.kairo.android.ai

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.kairo.android.api.ApiResult
import com.kairo.android.api.ApiSettings
import com.kairo.android.api.ChatReply
import com.kairo.android.api.DeviceStatus
import com.kairo.android.api.IntentResult
import com.kairo.android.api.KairoApiClient
import com.kairo.android.api.KairoApiException
import com.kairo.android.api.SecureTokenStore
import com.kairo.android.api.ServerHealth
import java.util.UUID

/**
 * KairoAI talks to the private API on the VPS for complex questions and
 * intent interpretation. Simple Android commands stay on the local brain.
 *
 * All methods do network work and must be called from a background thread.
 */
class KairoAI(context: Context) {
    private val appContext = context.applicationContext
    private val settings = ApiSettings(appContext)
    private val tokenStore = SecureTokenStore(appContext)
    private val conversationId: String = UUID.randomUUID().toString()
    private val history = ArrayList<Pair<String, String>>()

    fun baseUrl(): String = settings.baseUrl()

    fun isConfigured(): Boolean = KairoApiClient.isSecureBaseUrl(settings.baseUrl())

    fun hasToken(): Boolean = tokenStore.loadToken() != null

    fun health(): ApiResult<ServerHealth> = call { client().health() }

    /**
     * Saves the URL and authenticates this device. If a token already exists,
     * it is validated and renewed. Otherwise the device is registered with
     * the pairing key.
     */
    fun pair(baseUrl: String, registrationKey: String): ApiResult<ServerHealth> {
        val url = baseUrl.trim().trimEnd('/')
        if (!KairoApiClient.isSecureBaseUrl(url)) {
            return ApiResult.Failure("INSECURE_URL", "Use uma URL HTTPS valida.")
        }
        settings.saveBaseUrl(url)
        return call {
            val api = client()
            val existing = tokenStore.loadToken()
            if (!existing.isNullOrBlank()) {
                try {
                    val validation = api.validate(renew = true, token = existing)
                    validation.token?.let { tokenStore.saveToken(it) }
                    return@call api.health()
                } catch (e: KairoApiException) {
                    if (e.httpStatus != 401) throw e
                    tokenStore.clearToken()
                }
            }
            if (registrationKey.isBlank()) {
                throw KairoApiException(
                    "REGISTRATION_KEY_REQUIRED",
                    "Indique a chave de registo para emparelhar o dispositivo."
                )
            }
            val registration = api.register(deviceId(), deviceName(), registrationKey)
            tokenStore.saveToken(registration.token)
            api.health()
        }
    }

    fun deviceStatus(): ApiResult<DeviceStatus> = call {
        withAuth { client().deviceStatus() }
    }

    fun chat(message: String): ApiResult<ChatReply> {
        val snapshot = synchronized(history) { history.toList().takeLast(MAX_HISTORY) }
        val result = call {
            withAuth { client().chat(message, conversationId, snapshot) }
        }
        if (result is ApiResult.Success) {
            synchronized(history) {
                history.add("user" to message)
                history.add("assistant" to result.value.reply)
                while (history.size > MAX_HISTORY) {
                    history.removeAt(0)
                }
            }
        }
        return result
    }

    fun intent(text: String): ApiResult<IntentResult> = call {
        withAuth { client().intent(text) }
    }

    fun clearConversation() {
        synchronized(history) { history.clear() }
    }

    fun disconnect() {
        tokenStore.clearToken()
        clearConversation()
    }

    fun forget() {
        disconnect()
        settings.clearBaseUrl()
    }

    private fun client(): KairoApiClient {
        val url = settings.baseUrl()
        if (!KairoApiClient.isSecureBaseUrl(url)) {
            throw KairoApiException(
                "NOT_CONFIGURED",
                "Configure primeiro uma URL HTTPS da VPS."
            )
        }
        return KairoApiClient(baseUrl = url, tokenProvider = { tokenStore.loadToken() })
    }

    private fun <T> withAuth(block: () -> T): T {
        return try {
            block()
        } catch (e: KairoApiException) {
            if (e.httpStatus == 401) tokenStore.clearToken()
            throw e
        }
    }

    private fun <T> call(block: () -> T): ApiResult<T> {
        return try {
            ApiResult.Success(block())
        } catch (e: KairoApiException) {
            ApiResult.Failure(
                e.code,
                e.message ?: "Erro da VPS.",
                e.httpStatus
            )
        } catch (e: Exception) {
            ApiResult.Failure("ERROR", e.message ?: "Erro inesperado.")
        }
    }

    private fun deviceId(): String {
        val androidId = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ANDROID_ID
        )
        return androidId?.takeIf { it.isNotBlank() } ?: "kairo-device"
    }

    private fun deviceName(): String =
        Build.MODEL.takeIf { it.isNotBlank() } ?: "Android"

    companion object {
        private const val MAX_HISTORY = 10
    }
}
