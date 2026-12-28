package com.kairo.android.server

import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Verifica a ligacao real a VPS com GET /health (sem token: a rota e publica e nao gasta o modelo).
 * O token so e validado na primeira conversa (POST /api/chat).
 * Deve ser chamado fora da thread principal.
 */
object HealthCheck {

    data class Result(val ok: Boolean, val latencyMs: Long, val message: String)

    fun run(baseUrl: String): Result {
        val base = baseUrl.trim().trimEnd('/')
        if (!isAllowedBase(base)) {
            return Result(false, 0, "O endereço do servidor tem de usar HTTPS.")
        }
        val start = System.currentTimeMillis()
        return try {
            val conn = URL("$base/health").openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText().take(2000) } ?: ""
            conn.disconnect()
            val latency = System.currentTimeMillis() - start
            if (code == 200 && body.contains("\"kairo-api\"")) {
                Result(true, latency, "Servidor KAIRO ligado. O token é validado na primeira conversa.")
            } else {
                Result(false, latency, "Resposta inesperada do servidor (código $code).")
            }
        } catch (e: SocketTimeoutException) {
            Result(false, 0, "O servidor não respondeu a tempo.")
        } catch (e: IOException) {
            Result(false, 0, "Não consegui ligar ao servidor. Verifique a ligação à internet.")
        }
    }

    /** HTTPS obrigatorio; http so para o proprio dispositivo (testes). */
    fun isAllowedBase(base: String): Boolean =
        base.startsWith("https://") ||
            base.startsWith("http://127.0.0.1") ||
            base.startsWith("http://localhost")

    private const val TIMEOUT_MS = 8000
}
