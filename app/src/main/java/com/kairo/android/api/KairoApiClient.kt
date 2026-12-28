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
 * HTTPS client for the KAIRO API.
 *
 * Supports the VPS API described for KAIRO (GET /health, POST /api/chat with
 * Bearer token) and the private FASE 1 API (/api/v1/...).
 *
 * The client refuses plain HTTP. Only idempotent GET calls are retried.
 * POST calls are never retried automatically; each request gets an
 * X-Request-Id (or reuses the caller's id) so a safe retry can be made later.
 */
class KairoApiClient(
    baseUrl: String,
    private val mode: ApiMode = ApiMode.V1,
    private val tokenProvider: () -> String? = { null },
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 90_000,
    private val maxIdempotentRetries: Int = 1
) {
    private val baseUrl: String = normalizeBaseUrl(baseUrl)

    @Volatile
    private var cancelled = false

    @Volatile
    private var activeConnection: HttpsURLConnection? = null

    init {
        if (!isSecureBaseUrl(this.baseUrl)) {
            throw IllegalArgumentException("A URL da API deve usar https://")
        }
    }

    companion object {
        private val ENDPOINT_SUFFIXES = listOf(
            "/api/v1/auth/register",
            "/api/v1/auth/validate",
            "/api/v1/assistant/chat",
            "/api/v1/assistant/intent",
            "/api/v1/device/status",
            "/api/v1/health",
            "/api/v1",
            "/api/chat",
            "/health"
        )

        /**
         * Clean the base URL the user typed. Spaces and trailing slashes are
         * removed. If an endpoint path was pasted (for example /health,
         * /api/chat or /api/v1/health), it is stripped so the client does not
         * build a duplicated path like /health/health.
         */
        fun normalizeBaseUrl(value: String): String {
            var text = value.trim().trimEnd('/')
            for (suffix in ENDPOINT_SUFFIXES) {
                if (text.endsWith(suffix, ignoreCase = true)) {
                    val candidate = text.substring(0, text.length - suffix.length).trimEnd('/')
                    if (isSecureBaseUrl(candidate)) {
                        text = candidate
                        break
                    }
                }
            }
            return text
        }

        fun isSecureBaseUrl(value: String): Boolean {
            val text = value.trim().trimEnd('/').lowercase()
            if (!text.startsWith("https://")) return false
            val rest = text.removePrefix("https://")
            return rest.isNotBlank() && !rest.startsWith("/")
        }
    }

    /** Cancel the request in progress. A cancelled POST must not be retried. */
    fun cancel() {
        cancelled = true
        val connection = activeConnection
        try {
            connection?.disconnect()
        } catch (_: Exception) {
            // The connection is already closed.
        }
    }

    /**
     * Detect which API is behind the URL. The Node API exposes /health and
     * /api/chat; the FASE 1 API exposes /api/v1/health. No endpoint is guessed.
     */
    fun detectMode(): ApiMode {
        return try {
            val json = request(
                "GET",
                "/health",
                authenticated = false,
                idempotent = true,
                allowMissingOk = true,
                allowPlainText = true
            )
            if (isV1Health(json)) ApiMode.V1 else ApiMode.SIMPLE
        } catch (e: KairoApiException) {
            if (e.httpStatus == 404) return ApiMode.V1
            if (e.httpStatus == 401 || e.httpStatus == 403) return ApiMode.SIMPLE
            throw e
        }
    }

    fun health(): ServerHealth {
        return if (mode == ApiMode.V1) {
            val json = request(
                "GET",
                "/api/v1/health",
                authenticated = false,
                idempotent = true
            )
            parseV1Health(json)
        } else {
            val json = request(
                "GET",
                "/health",
                authenticated = true,
                requireToken = false,
                idempotent = true,
                allowMissingOk = true,
                allowPlainText = true
            )
            parseSimpleHealth(json)
        }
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

    /**
     * Chat with the VPS API: POST /api/chat with messages and Bearer token.
     *
     * The Node API accepts 1..12 messages, roles user/assistant only, and the
     * last message must come from the user. The list is checked locally before
     * any network call, so an invalid request is never sent.
     */
    fun simpleChat(messages: List<ChatMessage>, requestId: String? = null): ChatReply {
        val safeMessages = try {
            ChatHistoryBuilder.sanitize(messages)
        } catch (e: IllegalArgumentException) {
            throw KairoApiException(
                "INVALID_REQUEST",
                e.message ?: "Pedido de chat invalido."
            )
        }
        val array = JSONArray()
        for (message in safeMessages) {
            array.put(JSONObject().apply {
                put("role", message.role)
                put("content", message.content)
            })
        }
        val body = JSONObject().apply { put("messages", array) }
        val json = request(
            "POST",
            "/api/chat",
            body,
            authenticated = true,
            requestId = requestId,
            allowMissingOk = true
        )
        val reply = json.optString("reply", "").trim()
        if (reply.isEmpty()) {
            throw KairoApiException("INVALID_RESPONSE", "Resposta invalida da VPS.", 200)
        }
        return ChatReply(
            reply = reply,
            model = json.optString("model", ""),
            conversationId = json.optString("conversation_id", ""),
            done = json.optBoolean("done", true)
        )
    }

    /** Chat with the FASE 1 API: POST /api/v1/assistant/chat. */
    fun chat(
        message: String,
        conversationId: String? = null,
        history: List<Pair<String, String>> = emptyList(),
        requestId: String? = null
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
        val json = request(
            "POST",
            "/api/v1/assistant/chat",
            body,
            authenticated = true,
            requestId = requestId
        )
        return ChatReply(
            reply = json.optString("reply", ""),
            model = json.optString("model", ""),
            conversationId = json.optString("conversation_id", ""),
            done = true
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

    /** Start a secure pairing request and receive a one-time 6-digit code. */
    fun createPairingRequest(targetDeviceId: String? = null): PairingRequest {
        val body = JSONObject().apply {
            if (!targetDeviceId.isNullOrBlank()) {
                put("target_device_id", targetDeviceId.trim())
            }
        }
        val json = request("POST", "/api/v1/pairing/request", body, authenticated = true)
        return PairingRequest(
            pairingId = json.optString("pairing_id", ""),
            code = json.optString("code", ""),
            targetDeviceId = json.optString("target_device_id", ""),
            expiresAt = json.optLong("expires_at", 0L)
        )
    }

    /** Approve a code shown by another device. Both devices must consent. */
    fun approvePairing(code: String): PairingInfo {
        val body = JSONObject().apply { put("code", code.trim()) }
        val json = request("POST", "/api/v1/pairing/approve", body, authenticated = true)
        return parsePairing(json.optJSONObject("pairing") ?: JSONObject())
    }

    fun listPairings(): List<PairingInfo> {
        val json = request(
            "GET", "/api/v1/pairing", authenticated = true, idempotent = true
        )
        val array = json.optJSONArray("pairings") ?: JSONArray()
        return (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let { parsePairing(it) }
        }
    }

    fun revokePairing(pairingId: String): Boolean {
        val body = JSONObject().apply { put("pairing_id", pairingId) }
        val json = request("POST", "/api/v1/pairing/revoke", body, authenticated = true)
        return json.optBoolean("revoked", false)
    }

    private fun parsePairing(json: JSONObject): PairingInfo = PairingInfo(
        pairingId = json.optString("pairing_id", ""),
        role = json.optString("role", ""),
        peerDeviceId = json.optString("peer_device_id", ""),
        peerDeviceName = json.optString("peer_device_name", ""),
        status = json.optString("status", ""),
        createdAt = json.optLong("created_at", 0L),
        approvedAt = json.optLong("approved_at", 0L),
        revokedAt = json.optLong("revoked_at", 0L),
        codeExpiresAt = json.optLong("code_expires_at", 0L)
    )

    private fun isV1Health(json: JSONObject): Boolean {
        // Both APIs return service "kairo-api". Only the FASE 1 API exposes the
        // Ollama probe object with reachable/model_available; the Node API
        // returns {"status","service","model"} and must stay SIMPLE.
        val ollama = json.optJSONObject("ollama") ?: return false
        return ollama.has("reachable") || ollama.has("model_available")
    }

    private fun parseV1Health(json: JSONObject): ServerHealth {
        val ollama = json.optJSONObject("ollama")
        val reachable = ollama?.optBoolean("reachable", false) ?: false
        val modelAvailable = ollama?.optBoolean("model_available", false) ?: false
        return ServerHealth(
            status = json.optString("status", "unknown"),
            ollamaReachable = reachable,
            modelAvailable = modelAvailable,
            model = ollama?.optString("model", "") ?: "",
            mode = ApiMode.V1,
            aiAvailable = reachable && modelAvailable
        )
    }

    private fun parseSimpleHealth(json: JSONObject): ServerHealth {
        val rawStatus = json.optString("status", "").trim()
        val hasOk = json.has("ok")
        val okValue = json.optBoolean("ok", false)
        val plainText = json.optBoolean("_plain_text", false)
        val status = rawStatus.ifBlank {
            if (hasOk) {
                if (okValue) "ok" else "degraded"
            } else {
                "ok"
            }
        }
        val model = json.optString("model", "").ifBlank {
            json.optJSONObject("ollama")?.optString("model", "") ?: ""
        }
        val healthy = if (plainText) {
            val lower = rawStatus.lowercase()
            listOf("degrad", "down", "error", "offline", "unavailable")
                .none { lower.contains(it) }
        } else {
            status.equals("ok", ignoreCase = true) ||
                status.equals("healthy", ignoreCase = true) ||
                status.equals("up", ignoreCase = true) ||
                (rawStatus.isBlank() && hasOk && okValue)
        }
        return ServerHealth(
            status = if (healthy) "ok" else status,
            ollamaReachable = healthy,
            modelAvailable = healthy,
            model = model,
            mode = ApiMode.SIMPLE,
            aiAvailable = healthy
        )
    }

    private fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        authenticated: Boolean = false,
        idempotent: Boolean = false,
        explicitToken: String? = null,
        requireToken: Boolean = true,
        requestId: String? = null,
        allowMissingOk: Boolean = false,
        allowPlainText: Boolean = false
    ): JSONObject {
        val id = requestId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val attempts = if (idempotent) maxIdempotentRetries + 1 else 1
        for (attempt in 0 until attempts) {
            val error: KairoApiException = try {
                return requestOnce(
                    method, path, body, authenticated, id, explicitToken,
                    requireToken, allowMissingOk, allowPlainText
                )
            } catch (e: KairoApiException) {
                if (e.code != "NETWORK_ERROR" || e.httpStatus != null) throw e
                e
            } catch (e: IOException) {
                if (cancelled) {
                    throw KairoApiException("CANCELLED", "Pedido cancelado.")
                }
                KairoApiException("NETWORK_ERROR", "Sem ligacao a VPS.")
            }
            val canRetry = error.httpStatus == null &&
                error.code == "NETWORK_ERROR" &&
                !cancelled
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
        explicitToken: String?,
        requireToken: Boolean,
        allowMissingOk: Boolean,
        allowPlainText: Boolean
    ): JSONObject {
        if (cancelled) {
            throw KairoApiException("CANCELLED", "Pedido cancelado.")
        }
        val url = try {
            URL(baseUrl + path)
        } catch (e: Exception) {
            throw KairoApiException("INVALID_URL", "URL da API invalida.")
        }
        val rawConnection = url.openConnection()
        val connection = rawConnection as? HttpsURLConnection
            ?: throw KairoApiException("INSECURE_CONNECTION", "A ligacao a VPS tem de usar HTTPS.")
        activeConnection = connection
        try {
            connection.requestMethod = method
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.useCaches = false
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("X-Request-Id", requestId)
            connection.setRequestProperty("User-Agent", "KAIRO-Android/2.0")

            if (authenticated) {
                val token = explicitToken ?: tokenProvider()
                if (token.isNullOrBlank()) {
                    if (requireToken) {
                        throw KairoApiException("UNAUTHORIZED", "Dispositivo sem token.", 401)
                    }
                } else {
                    connection.setRequestProperty("Authorization", "Bearer $token")
                }
            }

            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                connection.outputStream.use { it.write(bytes) }
            }

            if (cancelled) {
                throw KairoApiException("CANCELLED", "Pedido cancelado.")
            }
            val status = connection.responseCode
            val contentType = connection.contentType
                ?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val rawTrim = raw.trim()
            val parsed = try {
                if (status == 404 && contentType.contains("html")) {
                    throw routeNotFound(method, path, status)
                }
                if (rawTrim.isEmpty()) JSONObject() else JSONObject(rawTrim)
            } catch (e: KairoApiException) {
                throw e
            } catch (e: Exception) {
                if (status == 404) throw routeNotFound(method, path, status)
                if (status in 200..299 && allowPlainText && isPlainTextHealth(rawTrim, contentType)) {
                    JSONObject()
                        .put("status", rawTrim.ifBlank { "ok" })
                        .put("_plain_text", true)
                } else {
                    throw KairoApiException(
                        "INVALID_RESPONSE",
                        invalidResponseMessage(status, contentType, rawTrim),
                        status
                    )
                }
            }
            if (status in 200..299) {
                if (allowMissingOk || parsed.optBoolean("ok", false)) return parsed
                throw KairoApiException(
                    "INVALID_RESPONSE",
                    invalidResponseMessage(status, contentType, rawTrim),
                    status
                )
            }
            val errorValue = parsed.opt("error")
            val errorObject = errorValue as? JSONObject
            val errorText = (errorValue as? String)?.trim().orEmpty()
            val code = errorObject?.optString("code", "")?.takeIf { it.isNotBlank() }
                ?: when (status) {
                    400, 422 -> "VALIDATION_ERROR"
                    401 -> "UNAUTHORIZED"
                    404 -> "ROUTE_NOT_FOUND"
                    else -> "HTTP_$status"
                }
            val serverMessage = errorObject?.optString("message", "")?.trim().orEmpty()
            val plainMessage = (parsed.opt("message") as? String)?.trim().orEmpty()
            val message = serverMessage.ifBlank { errorText }.ifBlank { plainMessage }
                .ifBlank { "Erro da VPS ($status)." }
            throw KairoApiException(code, message, status)
        } catch (e: KairoApiException) {
            throw e
        } catch (e: IOException) {
            if (cancelled) {
                throw KairoApiException("CANCELLED", "Pedido cancelado.")
            }
            throw KairoApiException("NETWORK_ERROR", "Sem ligacao a VPS.")
        } finally {
            if (activeConnection === connection) activeConnection = null
            try {
                connection.disconnect()
            } catch (_: Exception) {
                // Ignore close errors.
            }
        }
    }

    private fun isPlainTextHealth(raw: String, contentType: String): Boolean {
        if (raw.length > 64) return false
        if (contentType.contains("html") || contentType.contains("xml")) return false
        return raw.none { it == '<' || it == '{' || it == '[' }
    }

    private fun routeNotFound(method: String, path: String, status: Int): KairoApiException {
        return KairoApiException(
            "ROUTE_NOT_FOUND",
            "Rota nao encontrada na VPS: $method $path (HTTP $status). " +
                "Verifique o endereco base da API, sem caminhos como /api/v1.",
            status
        )
    }

    private fun invalidResponseMessage(status: Int, contentType: String, raw: String): String {
        val meta = buildString {
            append("HTTP ").append(status)
            if (contentType.isNotBlank()) append(", ").append(contentType)
        }
        val snippet = raw.replace(Regex("\\s+"), " ").trim().take(80)
        return if (snippet.isEmpty()) {
            "Resposta invalida da VPS ($meta)."
        } else {
            "Resposta invalida da VPS ($meta): $snippet"
        }
    }

}
