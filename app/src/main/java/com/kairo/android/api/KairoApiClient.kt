package com.kairo.android.api

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

class KairoApiException(
    val code: String,
    message: String,
    val httpStatus: Int? = null
) : Exception(message)

/**
 * HTTPS client for the KAIRO private API.
 *
 * The client refuses plain HTTP. Only idempotent GET calls are retried.
 * POST calls are never retried automatically; each request gets an
 * X-Request-Id so the server can reject duplicate work.
 */
class KairoApiClient(
    baseUrl: String,
    private val tokenProvider: () -> String? = { null },
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 90_000,
    private val maxIdempotentRetries: Int = 1
) {
    private val baseUrl: String = baseUrl.trim().trimEnd('/')

    init {
        if (!isSecureBaseUrl(this.baseUrl)) {
            throw IllegalArgumentException("A URL da API deve usar https://")
        }
    }

    companion object {
        fun isSecureBaseUrl(value: String): Boolean {
            val text = value.trim().lowercase()
            if (!text.startsWith("https://")) return false
            val rest = text.removePrefix("https://")
            return rest.isNotBlank() && !rest.startsWith("/")
        }
    }

    fun health(): ServerHealth {
        val json = request("GET", "/api/v1/health", idempotent = true)
        val ollama = json.optJSONObject("ollama")
        return ServerHealth(
            status = json.optString("status", "unknown"),
            ollamaReachable = ollama?.optBoolean("reachable", false) ?: false,
            modelAvailable = ollama?.optBoolean("model_available", false) ?: false,
            model = ollama?.optString("model", "") ?: ""
        )
    }

    fun register(deviceId: String, deviceName: String, registrationKey: String): DeviceRegistration {
        val body = JSONObject().apply {
            put("device_id", deviceId)
            put("device_name", deviceName)
            put("registration_key", registrationKey)
        }
        val json = request("POST", "/api/v1/auth/register", body)
        return DeviceRegistration(
            deviceId = json.optString("device_id", ""),
            token = json.optString("token", ""),
            expiresAt = json.optLong("expires_at", 0L),
            expiresIn = json.optLong("expires_in", 0L)
        )
    }

    fun validate(renew: Boolean = false, token: String? = null): DeviceValidation {
        val body = JSONObject().apply { put("renew", renew) }
        val json = request(
            "POST",
            "/api/v1/auth/validate",
            body,
            authenticated = true,
            explicitToken = token
        )
        val device = json.optJSONObject("device")
        return DeviceValidation(
            deviceId = device?.optString("device_id", "") ?: "",
            deviceName = device?.optString("device_name", "") ?: "",
            expiresAt = device?.optLong("expires_at", 0L) ?: 0L,
            expiresIn = json.optLong("expires_in", 0L),
            renewed = json.optBoolean("renewed", false),
            token = json.optString("token", "").takeIf { it.isNotBlank() }
        )
    }

    fun chat(
        message: String,
        conversationId: String? = null,
        history: List<Pair<String, String>> = emptyList()
    ): ChatReply {
        val body = JSONObject().apply {
            put("message", message)
            if (!conversationId.isNullOrBlank()) {
                put("conversation_id", conversationId)
            }
            if (history.isNotEmpty()) {
                val array = JSONArray()
                for ((role, content) in history) {
                    array.put(JSONObject().apply {
                        put("role", role)
                        put("content", content)
                    })
                }
                put("history", array)
            }
        }
        val json = request("POST", "/api/v1/assistant/chat", body, authenticated = true)
        return ChatReply(
            reply = json.optString("reply", ""),
            model = json.optString("model", ""),
            conversationId = json.optString("conversation_id", "")
        )
    }

    fun intent(text: String): IntentResult {
        val body = JSONObject().apply { put("text", text) }
        val json = request("POST", "/api/v1/assistant/intent", body, authenticated = true)
        val intent = json.optJSONObject("intent") ?: JSONObject()
        return IntentResult(
            intent = intent.optString("intent", "UNKNOWN"),
            application = intent.optString("application", ""),
            target = intent.optString("target", ""),
            recipient = intent.optString("recipient", ""),
            message = intent.optString("message", ""),
            query = intent.optString("query", ""),
            requiresConfirmation = intent.optBoolean("requires_confirmation", false),
            confidence = intent.optDouble("confidence", 0.0),
            model = json.optString("model", "")
        )
    }

    fun deviceStatus(): DeviceStatus {
        val json = request("GET", "/api/v1/device/status", authenticated = true, idempotent = true)
        val device = json.optJSONObject("device") ?: JSONObject()
        val limits = json.optJSONObject("limits") ?: JSONObject()
        return DeviceStatus(
            deviceId = device.optString("device_id", ""),
            deviceName = device.optString("device_name", ""),
            createdAt = device.optLong("created_at", 0L),
            lastSeen = device.optLong("last_seen", 0L),
            expiresAt = device.optLong("expires_at", 0L),
            requestsPerMinute = limits.optInt("ai_requests_per_minute", 0),
            maxMessageChars = limits.optInt("max_message_chars", 0)
        )
    }

    private fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        authenticated: Boolean = false,
        idempotent: Boolean = false,
        explicitToken: String? = null
    ): JSONObject {
        val requestId = UUID.randomUUID().toString()
        val attempts = if (idempotent) maxIdempotentRetries + 1 else 1
        for (attempt in 0 until attempts) {
            val error: KairoApiException = try {
                return requestOnce(
                    method, path, body, authenticated, requestId, explicitToken
                )
            } catch (e: KairoApiException) {
                if (e.code != "NETWORK_ERROR" || e.httpStatus != null) throw e
                e
            } catch (e: IOException) {
                KairoApiException("NETWORK_ERROR", "Sem ligacao a VPS.")
            }
            val canRetry = error.httpStatus == null && error.code == "NETWORK_ERROR"
            if (!canRetry || attempt == attempts - 1) throw error
            try {
                Thread.sleep(300L)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw error
            }
        }
        throw KairoApiException("NETWORK_ERROR", "Sem ligacao a VPS.")
    }

    private fun requestOnce(
        method: String,
        path: String,
        body: JSONObject?,
        authenticated: Boolean,
        requestId: String,
        explicitToken: String?
    ): JSONObject {
        val url = try {
            URL(baseUrl + path)
        } catch (e: Exception) {
            throw KairoApiException("INVALID_URL", "URL da API invalida.")
        }
        val rawConnection = url.openConnection()
        val connection = rawConnection as? HttpsURLConnection
            ?: throw KairoApiException("INSECURE_CONNECTION", "A ligacao a VPS tem de usar HTTPS.")
        try {
            connection.requestMethod = method
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.useCaches = false
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("X-Request-Id", requestId)
            connection.setRequestProperty("User-Agent", "KAIRO-Android/1.0")

            if (authenticated) {
                val token = explicitToken ?: tokenProvider()
                if (token.isNullOrBlank()) {
                    throw KairoApiException("UNAUTHORIZED", "Dispositivo sem token.", 401)
                }
                connection.setRequestProperty("Authorization", "Bearer $token")
            }

            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val parsed = try {
                if (raw.isBlank()) JSONObject() else JSONObject(raw)
            } catch (e: Exception) {
                throw KairoApiException("INVALID_RESPONSE", "Resposta invalida da VPS.", status)
            }
            if (status in 200..299) {
                if (parsed.optBoolean("ok", false)) return parsed
                throw KairoApiException("INVALID_RESPONSE", "Resposta invalida da VPS.", status)
            }
            val error = parsed.optJSONObject("error")
            val code = error?.optString("code", "")?.takeIf { it.isNotBlank() } ?: "HTTP_$status"
            val message = error?.optString("message", "")?.takeIf { it.isNotBlank() }
                ?: "Erro da VPS ($status)."
            throw KairoApiException(code, message, status)
        } finally {
            connection.disconnect()
        }
    }
}
