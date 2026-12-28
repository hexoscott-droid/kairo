package com.kairo.android.api

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import java.io.InputStream
import java.net.InetAddress
import java.net.SocketException
import java.security.KeyStore
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.TrustManagerFactory

/**
 * HTTPS integration test for the client against a local fake of the VPS API:
 * GET /health and POST /api/chat with Bearer token. It uses a test-only
 * self-signed certificate trusted explicitly by the test; production code
 * still uses the phone's normal certificate validation.
 */
class KairoApiClientHttpTest {
    private lateinit var serverSocket: SSLServerSocket
    private lateinit var serverThread: Thread
    private lateinit var baseUrl: String

    @Volatile
    private var lastAuth: String? = null

    @Volatile
    private var lastBody: String? = null

    @Volatile
    private var lastRequestId: String? = null

    @Volatile
    private var lastContentType: String? = null

    @Volatile
    private var healthResponse: String = """{"status":"ok","model":"gemma3:4b"}"""

    @Volatile
    private var healthContentType: String = "application/json; charset=utf-8"

    @Volatile
    private var notFoundResponse: String = """{"error":"nao encontrado"}"""

    @Volatile
    private var notFoundContentType: String = "application/json; charset=utf-8"

    @Volatile
    private var unauthorizedResponse: String = """{"error":"Token invalido"}"""

    @Volatile
    private var forcedChatStatus: Int? = null

    @Volatile
    private var forcedChatResponse: String = """{"error":"Envia entre 1 e 12 mensagens."}"""

    @Volatile
    private var chatRequestCount: Int = 0

    @Before
    fun setUp() {
        healthResponse = """{"status":"ok","model":"gemma3:4b"}"""
        healthContentType = "application/json; charset=utf-8"
        notFoundResponse = """{"error":"nao encontrado"}"""
        notFoundContentType = "application/json; charset=utf-8"
        unauthorizedResponse = """{"error":"Token invalido"}"""
        forcedChatStatus = null
        forcedChatResponse = """{"error":"Envia entre 1 e 12 mensagens."}"""
        chatRequestCount = 0
        serverSocket = TEST_SSL.serverSocketFactory.createServerSocket(
            0, 50, InetAddress.getByName("127.0.0.1")
        ) as SSLServerSocket
        baseUrl = "https://127.0.0.1:${serverSocket.localPort}"
        serverThread = Thread {
            while (!serverSocket.isClosed) {
                try {
                    val socket = serverSocket.accept()
                    socket.use { handleClient(it) }
                } catch (e: SocketException) {
                    // Server socket closed at the end of the test.
                } catch (e: Exception) {
                    // A failed test request is reported by the client side.
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    @After
    fun tearDown() {
        try {
            serverSocket.close()
        } catch (_: Exception) {
            // Already closed.
        }
    }

    private fun handleClient(socket: java.net.Socket) {
        val input = socket.getInputStream().buffered()
        val output = socket.getOutputStream()
        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) return
        val method = parts[0]
        val path = parts[1]
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] =
                    line.substring(idx + 1).trim()
            }
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        val bodyBytes = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(bodyBytes, read, length - read)
            if (n < 0) break
            read += n
        }
        val body = String(bodyBytes, 0, read, Charsets.UTF_8)

        val (status, response) = when {
            method == "GET" && path == "/health" -> Pair(200, healthResponse)
            method == "POST" && path == "/api/chat" -> handleChat(headers, body)
            else -> Pair(404, notFoundResponse)
        }
        val raw = response.toByteArray(Charsets.UTF_8)
        val reason = when (status) {
            200 -> "OK"
            401 -> "Unauthorized"
            404 -> "Not Found"
            else -> "Error"
        }
        val contentType = when {
            status == 404 -> notFoundContentType
            path == "/health" -> healthContentType
            else -> "application/json; charset=utf-8"
        }
        val header = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${raw.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(raw)
        output.flush()
    }

    private fun handleChat(
        headers: Map<String, String>,
        body: String
    ): Pair<Int, String> {
        lastAuth = headers["authorization"]
        lastRequestId = headers["x-request-id"]
        lastContentType = headers["content-type"]
        lastBody = body
        chatRequestCount++
        if (lastAuth != "Bearer token-de-teste") {
            return Pair(401, unauthorizedResponse)
        }
        forcedChatStatus?.let { status ->
            return Pair(status, forcedChatResponse)
        }
        val messages = JSONObject(body).optJSONArray("messages")
        // Same validation as the Node API on the VPS.
        if (messages == null || messages.length() !in 1..12) {
            return Pair(400, """{"error":"Envia entre 1 e 12 mensagens."}""")
        }
        val lastRole = messages.getJSONObject(messages.length() - 1).optString("role")
        if (lastRole != "user") {
            return Pair(400, """{"error":"A ultima mensagem deve ser do utilizador."}""")
        }
        val lastMessage = messages.getJSONObject(messages.length() - 1).optString("content")
        return Pair(
            200,
            JSONObject().apply {
                put("reply", "Resposta a: $lastMessage")
                put("model", "gemma3:4b")
                put("done", true)
            }.toString()
        )
    }

    private fun readLine(input: InputStream): String? {
        val builder = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (builder.isEmpty()) null else builder.toString()
            if (b == '\n'.code) {
                if (builder.isNotEmpty() && builder.last() == '\r') {
                    builder.setLength(builder.length - 1)
                }
                return builder.toString()
            }
            builder.append(b.toChar())
        }
    }

    @Test
    fun healthAndChatFollowTheSimpleApiContract() {
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        assertEquals(ApiMode.SIMPLE, client.detectMode())
        val health = client.health()
        assertTrue(health.aiAvailable)
        assertEquals("gemma3:4b", health.model)

        val messages = listOf(
            ChatMessage("user", "Ola KAIRO"),
            ChatMessage("assistant", "Ola, Senhor."),
            ChatMessage("user", "Que horas sao?")
        )
        val reply = client.simpleChat(messages, requestId = "pedido-001")
        assertEquals("Resposta a: Que horas sao?", reply.reply)
        assertEquals("gemma3:4b", reply.model)
        assertTrue(reply.done)

        assertEquals("Bearer token-de-teste", lastAuth)
        assertEquals("pedido-001", lastRequestId)
        assertNotNull(lastContentType)
        assertTrue(lastContentType!!.startsWith("application/json"))
        val sent = JSONObject(lastBody ?: "{}").getJSONArray("messages")
        assertEquals(3, sent.length())
        assertEquals("user", sent.getJSONObject(0).getString("role"))
        assertEquals("Ola KAIRO", sent.getJSONObject(0).getString("content"))
        assertEquals("assistant", sent.getJSONObject(1).getString("role"))
        assertEquals("user", sent.getJSONObject(2).getString("role"))
    }

    @Test
    fun healthWithVersionOrOllamaFieldStaysSimple() {
        healthResponse = """{"status":"ok","version":"1.0.0","ollama":{"model":"gemma3:4b"}}"""
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        assertEquals(ApiMode.SIMPLE, client.detectMode())
        val health = client.health()
        assertTrue(health.aiAvailable)
        assertEquals("gemma3:4b", health.model)
    }

    @Test
    fun plainTextHealthIsAccepted() {
        healthResponse = "OK"
        healthContentType = "text/plain; charset=utf-8"
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        assertEquals(ApiMode.SIMPLE, client.detectMode())
        assertTrue(client.health().aiAvailable)
    }

    @Test
    fun htmlHealthReportsHttpStatusAndContentType() {
        healthResponse = "<html><body>Not found</body></html>"
        healthContentType = "text/html; charset=utf-8"
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        val error = try {
            client.detectMode()
            null
        } catch (e: KairoApiException) {
            e
        }
        assertNotNull(error)
        assertEquals("INVALID_RESPONSE", error!!.code)
        assertTrue(error.message!!.contains("HTTP 200"))
        assertTrue(error.message!!.contains("text/html"))
    }

    @Test
    fun secondTurnKeepsConversationHistory() {
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        val first = listOf(ChatMessage("user", "Ola"))
        val firstReply = client.simpleChat(first, requestId = "turno-1")
        assertEquals("Resposta a: Ola", firstReply.reply)

        val second = first + listOf(
            ChatMessage("assistant", firstReply.reply),
            ChatMessage("user", "Lembras-te?")
        )
        val secondReply = client.simpleChat(second, requestId = "turno-2")
        assertEquals("Resposta a: Lembras-te?", secondReply.reply)
        assertEquals("turno-2", lastRequestId)
        val sent = JSONObject(lastBody ?: "{}").getJSONArray("messages")
        assertEquals(3, sent.length())
        assertEquals("assistant", sent.getJSONObject(1).getString("role"))
        assertEquals(firstReply.reply, sent.getJSONObject(1).getString("content"))
    }

    @Test
    fun wrongTokenReturnsHttp401() {
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-errado" }
        )
        val error = try {
            client.simpleChat(listOf(ChatMessage("user", "ola")))
            null
        } catch (e: KairoApiException) {
            e
        }
        assertNotNull(error)
        assertEquals(401, error!!.httpStatus)
        assertEquals("UNAUTHORIZED", error.code)
        assertEquals("Token invalido", error.message)
    }

    @Test
    fun nodeStyle401StringErrorIsMappedToUnauthorized() {
        unauthorizedResponse = """{"error":"Nao autorizado."}"""
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-errado" }
        )
        val error = try {
            client.simpleChat(listOf(ChatMessage("user", "ola")))
            null
        } catch (e: KairoApiException) {
            e
        }
        assertNotNull(error)
        assertEquals(401, error!!.httpStatus)
        assertEquals("UNAUTHORIZED", error.code)
        assertEquals("Nao autorizado.", error.message)
    }

    @Test
    fun nodeHealthWithServiceFieldIsDetectedAsSimple() {
        healthResponse = """{"status":"ok","service":"kairo-api","model":"gemma3:4b"}"""
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        assertEquals(ApiMode.SIMPLE, client.detectMode())
        val health = client.health()
        assertTrue(health.aiAvailable)
        assertEquals(ApiMode.SIMPLE, health.mode)
        assertEquals("gemma3:4b", health.model)
    }

    @Test
    fun v1HealthWithOllamaProbeStaysV1() {
        healthResponse = """{"ok":true,"status":"ok","service":"kairo-api","version":"1.0","ollama":{"reachable":true,"model":"gemma3:4b","model_available":true}}"""
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { null }
        )
        assertEquals(ApiMode.V1, client.detectMode())
    }

    @Test
    fun html404OnWrongPrefixReportsRouteError() {
        notFoundResponse =
            "<!DOCTYPE html><html><body><pre>Cannot GET /api/v1/health</pre></body></html>"
        notFoundContentType = "text/html; charset=utf-8"
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.V1,
            tokenProvider = { "token-de-teste" }
        )
        val error = try {
            client.health()
            null
        } catch (e: KairoApiException) {
            e
        }
        assertNotNull(error)
        assertEquals("ROUTE_NOT_FOUND", error!!.code)
        assertEquals(404, error.httpStatus)
        assertTrue(error.message!!.contains("GET /api/v1/health"))
        assertTrue(error.message!!.contains("HTTP 404"))
        assertFalse(error.message!!.contains("<"))
    }

    @Test
    fun pastedEndpointInBaseUrlDoesNotDuplicatePaths() {
        val client = KairoApiClient(
            baseUrl = "$baseUrl/health/",
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        assertEquals(ApiMode.SIMPLE, client.detectMode())
        val reply = client.simpleChat(listOf(ChatMessage("user", "Ola")), requestId = "normalizado")
        assertEquals("Resposta a: Ola", reply.reply)
    }

    @Test
    fun chatBodyUsesOnlyUserAndAssistantRoles() {
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        client.simpleChat(
            listOf(
                ChatMessage("user", "Ola"),
                ChatMessage("assistant", "Ola, Senhor."),
                ChatMessage("user", "Tudo bem?")
            ),
            requestId = "contrato"
        )
        val sent = JSONObject(lastBody ?: "{}").getJSONArray("messages")
        assertEquals(3, sent.length())
        for (i in 0 until sent.length()) {
            val role = sent.getJSONObject(i).getString("role")
            assertTrue(role == "user" || role == "assistant")
        }
    }

    @Test
    fun emptyMessageListIsRejectedWithoutNetworkCall() {
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        val error = try {
            client.simpleChat(emptyList())
            null
        } catch (e: KairoApiException) {
            e
        }
        assertNotNull(error)
        assertEquals("INVALID_REQUEST", error!!.code)
        assertEquals(0, chatRequestCount)
    }

    @Test
    fun oneMessageIsAccepted() {
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        val reply = client.simpleChat(listOf(ChatMessage("user", "Ola")))
        assertEquals("Resposta a: Ola", reply.reply)
        val sent = JSONObject(lastBody ?: "{}").getJSONArray("messages")
        assertEquals(1, sent.length())
    }

    @Test
    fun exactlyTwelveMessagesAreAccepted() {
        val messages = ArrayList<ChatMessage>()
        for (i in 0 until 11) {
            messages.add(ChatMessage(if (i % 2 == 0) "user" else "assistant", "m$i"))
        }
        messages.add(ChatMessage("user", "actual"))
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        val reply = client.simpleChat(messages)
        assertEquals("Resposta a: actual", reply.reply)
        val sent = JSONObject(lastBody ?: "{}").getJSONArray("messages")
        assertEquals(12, sent.length())
        assertEquals("user", sent.getJSONObject(11).getString("role"))
    }

    @Test
    fun moreThanTwelveMessagesAreCutToTwelveBeforeSending() {
        val messages = ArrayList<ChatMessage>()
        for (i in 0 until 14) {
            messages.add(ChatMessage(if (i % 2 == 0) "user" else "assistant", "old$i"))
        }
        messages.add(ChatMessage("user", "actual"))
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        val reply = client.simpleChat(messages)
        assertEquals("Resposta a: actual", reply.reply)
        val sent = JSONObject(lastBody ?: "{}").getJSONArray("messages")
        assertEquals(12, sent.length())
        assertEquals("user", sent.getJSONObject(11).getString("role"))
        assertEquals("actual", sent.getJSONObject(11).getString("content"))
    }

    @Test
    fun trailingAssistantMessageIsDroppedSoLastIsUser() {
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        val reply = client.simpleChat(
            listOf(
                ChatMessage("user", "Ola"),
                ChatMessage("assistant", "Ola, senhor.")
            )
        )
        assertEquals("Resposta a: Ola", reply.reply)
        val sent = JSONObject(lastBody ?: "{}").getJSONArray("messages")
        assertEquals(1, sent.length())
        assertEquals("user", sent.getJSONObject(0).getString("role"))
    }

    @Test
    fun validationError400IsReportedAndNotRetried() {
        forcedChatStatus = 400
        forcedChatResponse = """{"error":"Envia entre 1 e 12 mensagens."}"""
        val client = KairoApiClient(
            baseUrl = baseUrl,
            mode = ApiMode.SIMPLE,
            tokenProvider = { "token-de-teste" }
        )
        val error = try {
            client.simpleChat(listOf(ChatMessage("user", "Ola")))
            null
        } catch (e: KairoApiException) {
            e
        }
        assertNotNull(error)
        assertEquals("VALIDATION_ERROR", error!!.code)
        assertEquals(400, error.httpStatus)
        assertEquals("Envia entre 1 e 12 mensagens.", error.message)
        assertEquals(1, chatRequestCount)
    }

    @Test
    fun plainHttpIsRejectedBeforeAnyConnection() {
        assertFalse(KairoApiClient.isSecureBaseUrl("http://127.0.0.1:3080"))
        val error = try {
            KairoApiClient("http://127.0.0.1:3080", ApiMode.SIMPLE)
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertNotNull(error)
    }

    companion object {
        private lateinit var TEST_SSL: SSLContext

        @BeforeClass
        @JvmStatic
        fun setUpTls() {
            val password = "changeit".toCharArray()
            val keyStore = KeyStore.getInstance("PKCS12")
            KairoApiClientHttpTest::class.java.classLoader
                ?.getResourceAsStream("kairo_test.p12")
                ?.use { keyStore.load(it, password) }
                ?: throw IllegalStateException("kairo_test.p12 em falta")
            val keyManagers = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm()
            ).apply { init(keyStore, password) }
            val trustManagers = TrustManagerFactory.getInstance(
                TrustManagerFactory.getDefaultAlgorithm()
            ).apply { init(keyStore) }
            TEST_SSL = SSLContext.getInstance("TLS").apply {
                init(keyManagers.keyManagers, trustManagers.trustManagers, null)
            }
            // The test client trusts this local test certificate only.
            HttpsURLConnection.setDefaultSSLSocketFactory(TEST_SSL.socketFactory)
        }
    }
}
