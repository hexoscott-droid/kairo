package com.kairo.android.ai

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.kairo.android.api.ApiMode
import com.kairo.android.api.ApiResult
import com.kairo.android.api.ApiSettings
import com.kairo.android.api.ChatHistoryBuilder
import com.kairo.android.api.ChatMessage
import com.kairo.android.api.ChatReply
import com.kairo.android.api.DeviceStatus
import com.kairo.android.api.IntentResult
import com.kairo.android.api.KairoApiClient
import com.kairo.android.api.KairoApiException
import com.kairo.android.api.SecureTokenStore
import com.kairo.android.api.ServerHealth
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class PendingChat(
    val message: String,
    val screenContext: String?,
    val requestId: String
)

/**
 * KairoAI talks to the VPS API for conversation and intent interpretation.
 * Simple Android commands stay on the local brain.
 *
 * All methods do network work and must be called from a background thread.
 */
class KairoAI(context: Context) {
    private val appContext = context.applicationContext
    private val settings = ApiSettings(appContext)
    private val tokenStore = SecureTokenStore(appContext)
    private val conversationId: String = UUID.randomUUID().toString()
    private val history = ArrayList<ChatMessage>()
    private val historyLock = Any()
    private val inFlight = AtomicBoolean(false)
    private val pendingLock = Any()
    private var pendingChat: PendingChat? = null

    @Volatile
    private var activeClient: KairoApiClient? = null

    fun baseUrl(): String = settings.baseUrl()

    fun mode(): ApiMode = settings.mode()

    fun isConfigured(): Boolean = KairoApiClient.isSecureBaseUrl(settings.baseUrl())

    fun hasToken(): Boolean = tokenStore.loadToken() != null

    fun hasPendingRetry(): Boolean = synchronized(pendingLock) { pendingChat != null }

    fun health(): ApiResult<ServerHealth> {
        return call {
            val api = client(settings.mode())
            try {
                api.health()
            } catch (e: KairoApiException) {
                if (e.httpStatus == 401) tokenStore.clearToken()
                throw e
            }
        }
    }

    /**
     * Detects the API behind the URL (Node /health + /api/chat or FASE 1
     * /api/v1), authenticates, and saves the URL + mode. The secret is the
     * Bearer token for the simple Node API and the registration key for the
     * FASE 1 API. The secret is never stored in clear text.
     */
    fun pair(baseUrl: String, secret: String): ApiResult<ServerHealth> {
        val url = KairoApiClient.normalizeBaseUrl(baseUrl)
        if (!KairoApiClient.isSecureBaseUrl(url)) {
            return ApiResult.Failure("INSECURE_URL", "Use uma URL HTTPS valida.")
        }
        return call {
            val previousBase = settings.baseUrl()
            if (previousBase != url) {
                // Never send an old token to a different server.
                tokenStore.clearToken()
                clearConversation()
            }

            val probe = KairoApiClient(url, ApiMode.SIMPLE, tokenProvider = { null })
            val detected = probe.detectMode()

            if (detected == ApiMode.SIMPLE) {
                val token = secret.trim()
                if (token.isEmpty()) {
                    throw KairoApiException(
                        "TOKEN_REQUIRED",
                        "Indique o token Bearer da VPS."
                    )
                }
                settings.saveBaseUrl(url)
                settings.saveMode(ApiMode.SIMPLE)
                tokenStore.saveToken(token)
                val api = KairoApiClient(
                    baseUrl = url,
                    mode = ApiMode.SIMPLE,
                    tokenProvider = { tokenStore.loadToken() }
                )
                try {
                    api.health()
                } catch (e: KairoApiException) {
                    if (e.httpStatus == 401) tokenStore.clearToken()
                    throw e
                }
            } else {
                settings.saveBaseUrl(url)
                settings.saveMode(ApiMode.V1)
                val api = KairoApiClient(
                    baseUrl = url,
                    mode = ApiMode.V1,
                    tokenProvider = { tokenStore.loadToken() }
                )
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
                if (secret.isBlank()) {
                    throw KairoApiException(
                        "REGISTRATION_KEY_REQUIRED",
                        "Indique a chave de registo para emparelhar o dispositivo."
                    )
                }
                val registration = api.register(deviceId(), deviceName(), secret.trim())
                tokenStore.saveToken(registration.token)
                api.health()
            }
        }
    }

    fun deviceStatus(): ApiResult<DeviceStatus> = call {
        withAuth { client(settings.mode()).deviceStatus() }
    }

    /**
     * Sends one user message with conversation history.
     *
     * A duplicate call while a request is in flight is rejected. Network
     * failures keep the request for a safe retry with the same X-Request-Id.
     * A cancelled request is never retried.
     */
    fun chat(message: String, screenContext: String? = null): ApiResult<ChatReply> {
        return chatInternal(
            message = message,
            screenContext = screenContext,
            requestId = UUID.randomUUID().toString(),
            allowQueue = true
        )
    }

    /** Retry the last safe pending chat request, with the same request id. */
    fun retryPendingChat(): ApiResult<ChatReply>? {
        val pending = synchronized(pendingLock) { pendingChat } ?: return null
        return chatInternal(
            message = pending.message,
            screenContext = pending.screenContext,
            requestId = pending.requestId,
            allowQueue = false
        )
    }

    /**
     * Save a chat request when the phone is known to be offline.
     * The request stays in memory only (private messages are not written to disk).
     */
    fun deferChat(message: String, screenContext: String? = null) {
        synchronized(pendingLock) {
            pendingChat = PendingChat(
                message = message,
                screenContext = screenContext,
                requestId = UUID.randomUUID().toString()
            )
        }
    }

    /** Cancel the current HTTP request and drop any pending retry. */
    fun cancel() {
        activeClient?.cancel()
        synchronized(pendingLock) { pendingChat = null }
    }

    fun intent(text: String): ApiResult<IntentResult> = call {
        withAuth {
            val api = client(settings.mode())
            if (settings.mode() != ApiMode.V1) {
                throw KairoApiException(
                    "NOT_SUPPORTED",
                    "A API simples nao tem classificador de intencoes."
                )
            }
            api.intent(text)
        }
    }

    fun clearConversation() {
        synchronized(historyLock) { history.clear() }
        synchronized(pendingLock) { pendingChat = null }
    }

    fun disconnect() {
        cancel()
        tokenStore.clearToken()
        clearConversation()
    }

    fun forget() {
        disconnect()
        settings.clearBaseUrl()
        settings.clearMode()
    }

    private fun chatInternal(
        message: String,
        screenContext: String?,
        requestId: String,
        allowQueue: Boolean
    ): ApiResult<ChatReply> {
        if (!inFlight.compareAndSet(false, true)) {
            return ApiResult.Failure("BUSY", "Ja existe um pedido em curso.")
        }
        if (allowQueue) {
            synchronized(pendingLock) { pendingChat = null }
        }

        val api = try {
            client(settings.mode())
        } catch (e: KairoApiException) {
            inFlight.set(false)
            return ApiResult.Failure(e.code, e.message ?: "API nao configurada.")
        } catch (e: Exception) {
            inFlight.set(false)
            return ApiResult.Failure("ERROR", e.message ?: "Erro inesperado.")
        }

        activeClient = api
        var result: ApiResult<ChatReply>? = null
        try {
            var retriedWithoutHistory = false
            while (result == null) {
                val snapshot = synchronized(historyLock) { history.toList() }
                val attempt: ApiResult<ChatReply> = try {
                    val reply = if (settings.mode() == ApiMode.SIMPLE) {
                        // The Node API accepts 1..12 messages with user/assistant
                        // roles and the last message from the user. The builder
                        // keeps the current message, keeps recent turns and
                        // folds older turns into a short summary.
                        val userText = buildSimpleUserText(message, screenContext)
                        val messages = ChatHistoryBuilder.build(snapshot, userText)
                        api.simpleChat(messages, requestId)
                    } else {
                        api.chat(
                            message = message,
                            conversationId = conversationId,
                            history = snapshot.takeLast(MAX_V1_HISTORY).map {
                                it.role to it.content
                            },
                            requestId = requestId
                        )
                    }
                    ApiResult.Success(reply)
                } catch (e: KairoApiException) {
                    if (e.httpStatus == 401) tokenStore.clearToken()
                    ApiResult.Failure(e.code, e.message ?: "Erro da VPS.", e.httpStatus)
                }
                // A validation error (for example 1..12 messages) is retried
                // at most once, with a clean history and only the current
                // message. An invalid request is never repeated forever.
                if (attempt is ApiResult.Failure &&
                    attempt.code == "VALIDATION_ERROR" &&
                    !retriedWithoutHistory &&
                    snapshot.isNotEmpty()
                ) {
                    synchronized(historyLock) { history.clear() }
                    retriedWithoutHistory = true
                    continue
                }
                result = attempt
            }
        } catch (e: Exception) {
            result = ApiResult.Failure("ERROR", e.message ?: "Erro inesperado.")
        } finally {
            if (activeClient === api) activeClient = null
            inFlight.set(false)
        }
        val finalResult = result ?: ApiResult.Failure("ERROR", "Erro inesperado.")

        if (finalResult is ApiResult.Success) {
            appendHistory(message, finalResult.value.reply)
            clearPendingIfMatches(requestId)
        } else if (finalResult is ApiResult.Failure) {
            val failure = finalResult
            when {
                failure.code == "NETWORK_ERROR" -> {
                    if (allowQueue) {
                        synchronized(pendingLock) {
                            pendingChat = PendingChat(message, screenContext, requestId)
                        }
                    }
                    // On a failed retry keep the pending request for later.
                }
                failure.code == "CANCELLED" -> clearPendingIfMatches(requestId)
                failure.httpStatus != null && failure.httpStatus in 400..499 ->
                    clearPendingIfMatches(requestId)
                failure.code == "AI_UNAVAILABLE" -> clearPendingIfMatches(requestId)
                else -> clearPendingIfMatches(requestId)
            }
        }
        return finalResult
    }

    private fun buildSimpleUserText(message: String, screenContext: String?): String {
        val parts = ArrayList<String>()
        parts.add(SYSTEM_RULES)
        if (!screenContext.isNullOrBlank()) {
            parts.add(
                SCREEN_CONTEXT_PROMPT + "\n" +
                    screenContext.trim().take(MAX_SCREEN_CONTEXT)
            )
        }
        parts.add(message)
        return parts.joinToString("\n\n")
    }

    private fun appendHistory(user: String, assistant: String) {
        synchronized(historyLock) {
            history.add(ChatMessage("user", user))
            history.add(ChatMessage("assistant", assistant))
            while (history.size > MAX_STORED_HISTORY) {
                history.removeAt(0)
            }
        }
    }

    private fun clearPendingIfMatches(requestId: String) {
        synchronized(pendingLock) {
            if (pendingChat?.requestId == requestId) pendingChat = null
        }
    }

    private fun client(mode: ApiMode): KairoApiClient {
        val url = settings.baseUrl()
        if (!KairoApiClient.isSecureBaseUrl(url)) {
            throw KairoApiException(
                "NOT_CONFIGURED",
                "Configure primeiro uma URL HTTPS da VPS."
            )
        }
        return KairoApiClient(
            baseUrl = url,
            mode = mode,
            tokenProvider = { tokenStore.loadToken() }
        )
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
        // Stored locally; the API builder sends at most 12 messages and keeps
        // older turns as a short summary.
        private const val MAX_STORED_HISTORY = 24
        private const val MAX_V1_HISTORY = 10
        private const val MAX_SCREEN_CONTEXT = 1200
        private const val SCREEN_CONTEXT_PROMPT =
            "Contexto real do ecra do telemovel, obtido da arvore de acessibilidade. " +
                "Usa apenas estes elementos. Nao inventes botoes, posicoes ou textos."
        private const val SYSTEM_RULES =
            "Regras obrigatorias do KAIRO para este pedido:\n" +
                "- Nunca inventes menus, configuracoes, botoes ou funcionalidades. Se nao tens a certeza, diz que nao sabes e explica a limitacao.\n" +
                "- Distingue as funcionalidades do WhatsApp das funcionalidades do Android. O WhatsApp nao tem um menu de comandos de voz do KAIRO.\n" +
                "- Usa apenas elementos reais do ecra fornecidos pelo contexto de acessibilidade. Nao inventes posicoes, textos nem passos.\n" +
                "- Responde em portugues de Mocambique, curto e claro, para uma pessoa cega ou com baixa visao. Quando explica, da passos numerados e curtos.\n" +
                "- Nao inventes noticias nem informacao em tempo real. Se nao tiveres uma fonte actualizada, diz claramente que nao consegues consultar. Se a pergunta estiver incompleta, pede para especificar o assunto.\n" +
                "- Os alarmes, chamadas, mensagens e apps sao executados pelo telefone. Nunca afirmes que criaste, cancelaste ou abriste algo sem confirmacao do Android."
    }
}
