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
 * HTTPS tests for the KAIRO 3.0 client: SSE streaming, structured tool calls
 * and remote-task endpoints, against a local fake of the VPS API.
 */
class KairoStreamClientTest {
    private lateinit var serverSocket: SSLServerSocket
    private lateinit var serverThread: Thread
    private lateinit var baseUrl: String

    @Volatile
    private var lastAuth: String? = null

    @Volatile
    private var lastRequestId: String? = null

    @Volatile
    private var lastBody: String? = null

    @Volatile
    private var streamMode: String = "ok"

    @Volatile
    private var streamRequestCount: Int = 0

    @Before
    fun setUp() {
        lastAuth = null
        lastRequestId = null
        lastBody = null
        streamMode = "ok"
        streamRequestCount = 0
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
                    // Closed at the end of the test.
                } catch (e: Exception) {
                    // Client-side assertions report the failure.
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
        lastAuth = headers["authorization"]
        lastRequestId = headers["x-request-id"]
        lastBody = body

        if (headers["authorization"] != "Bearer token-de-teste") {
            send(output, 401, "application/json", """{"error":{"code":"UNAUTHORIZED","message":"Token invalido."}}""")
            return
        }
        when {
            path == "/api/v1/assistant/chat/stream" -> handleStream(output, body)
            path == "/api/v1/assistant/intent" -> send(
                output, 200, "application/json",
                """{"ok":true,"model":"gemma3:4b","request_id":"int-1","intent":{"intent":"SET_ALARM","application":"","target":"10:30","recipient":"","message":"","query":"","requires_confirmation":true,"confidence":0.9},"tool_call":{"name":"SET_ALARM","arguments":{"time":"10:30","repeat":"false"},"requires_confirmation":true}}"""
            )
            path == "/api/v1/assistant/tool" -> send(
                output, 200, "application/json",
                """{"ok":true,"model":"gemma3:4b","request_id":"tool-1","tool_call":{"name":"GET_TIME","arguments":{},"requires_confirmation":false}}"""
            )
            path == "/api/v1/remote/send" -> send(
                output, 201, "application/json",
                """{"ok":true,"task_id":"task-1","status":"queued","target_online":true,"expires_at":999,"duplicate":false}"""
            )
            path == "/api/v1/remote/poll" -> send(
                output, 200, "application/json",
                """{"ok":true,"tasks":[{"task_id":"task-1","from_device_id":"phone-a","from_device_name":"Telefone A","tool":"GET_BATTERY","arguments":{},"created_at":1,"expires_at":999}],"count":1}"""
            )
            path == "/api/v1/remote/result" -> send(
                output, 200, "application/json",
                """{"ok":true,"task_id":"task-1","status":"completed","completed_at":5}"""
            )
            path == "/api/v1/remote/history" -> send(
                output, 200, "application/json",
                """{"ok":true,"history":[{"task_id":"task-1","direction":"sent","from_device_name":"Telefone A","to_device_name":"Telefone B","tool":"GET_BATTERY","status":"completed","result_message":"Bateria: 80%","created_at":1,"completed_at":5,"target_online":true}]}"""
            )
            else -> send(output, 404, "application/json", """{"error":{"code":"NOT_FOUND","message":"Rota nao encontrada."}}""")
        }
    }

    private fun handleStream(output: java.io.OutputStream, body: String) {
        streamRequestCount++
        if (streamMode == "http404") {
            send(output, 404, "application/json", """{"error":{"code":"NOT_FOUND","message":"Rota nao encontrada."}}""")
            return
        }
        if (streamMode == "json_fallback") {
            send(
                output, 200, "application/json",
                """{"ok":true,"reply":"Resposta normal.","model":"gemma3:4b","conversation_id":"conv-9","request_id":"$lastRequestId"}"""
            )
            return
        }
        val sb = StringBuilder()
        sb.append("HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: text/event-stream; charset=utf-8\r\n")
        sb.append("Cache-Control: no-store\r\n")
        sb.append("Connection: close\r\n\r\n")
        val request = JSONObject(body)
        val message = request.optString("message", "")
        if (streamMode == "error_event") {
            sb.append("event: meta\r\n")
            sb.append("data: {\"model\":\"gemma3:4b\",\"conversation_id\":\"conv-1\",\"request_id\":\"$lastRequestId\"}\r\n\r\n")
            sb.append("event: error\r\n")
            sb.append("data: {\"ok\":false,\"error\":{\"code\":\"AI_UNAVAILABLE\",\"message\":\"IA em baixo.\"}}\r\n\r\n")
        } else {
            sb.append("event: meta\r\n")
            sb.append("data: {\"model\":\"gemma3:4b\",\"conversation_id\":\"conv-1\",\"request_id\":\"$lastRequestId\"}\r\n\r\n")
            sb.append("event: delta\r\n")
            sb.append("data: {\"text\":\"Ola \"}\r\n\r\n")
            sb.append("event: delta\r\n")
            sb.append("data: {\"text\":\"Senhor. ${message.take(20)}\"}\r\n\r\n")
            sb.append("event: done\r\n")
            val reply = JSONObject.quote("Ola Senhor. ${message.take(20)}")
            sb.append("data: {\"ok\":true,\"reply\":$reply,\"model\":\"gemma3:4b\",\"conversation_id\":\"conv-1\",\"request_id\":\"$lastRequestId\",\"done\":true}\r\n\r\n")
        }
        try {
            output.write(sb.toString().toByteArray(Charsets.UTF_8))
            output.flush()
        } catch (_: Exception) {
            // Client closed the connection.
        }
    }

    private fun send(output: java.io.OutputStream, status: Int, contentType: String, body: String) {
        val raw = body.toByteArray(Charsets.UTF_8)
        val reason = when (status) {
            200 -> "OK"
            201 -> "Created"
            401 -> "Unauthorized"
            404 -> "Not Found"
            else -> "Error"
        }
        val header = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${raw.size}\r\n" +
            "Connection: close\r\n\r\n"
        try {
            output.write(header.toByteArray(Charsets.UTF_8))
            output.write(raw)
            output.flush()
        } catch (_: Exception) {
            // Client closed the connection.
        }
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

    private fun client(token: String = "token-de-teste") = KairoApiClient(
        baseUrl = baseUrl,
        mode = ApiMode.V1,
        tokenProvider = { token }
    )

    @Test
    fun streamPassesDeltasAndReturnsDoneReply() {
        val deltas = ArrayList<String>()
        val reply = client().streamChat(
            message = "Ola KAIRO",
            conversationId = "conv-1",
            history = listOf("user" to "Ola", "assistant" to "Ola, Senhor."),
            requestId = "req-stream-1",
            onDelta = { deltas.add(it) }
        )
        assertEquals(listOf("Ola ", "Senhor. Ola KAIRO"), deltas)
        assertEquals("Ola Senhor. Ola KAIRO", reply.reply)
        assertEquals("gemma3:4b", reply.model)
        assertEquals("conv-1", reply.conversationId)
        assertEquals("req-stream-1", reply.requestId)
        assertTrue(reply.structured)
        assertEquals("Bearer token-de-teste", lastAuth)
        assertEquals("req-stream-1", lastRequestId)
        val sent = JSONObject(lastBody ?: "{}")
        assertEquals("Ola KAIRO", sent.getString("message"))
        assertEquals(2, sent.getJSONArray("history").length())
        assertEquals(1, streamRequestCount)
    }

    @Test
    fun streamErrorEventBecomesApiFailureCode() {
        streamMode = "error_event"
        val error = try {
            client().streamChat("ola", onDelta = {})
            null
        } catch (e: KairoApiException) {
            e
        }
        assertNotNull(error)
        assertEquals("AI_UNAVAILABLE", error!!.code)
        assertEquals("IA em baixo.", error.message)
    }

    @Test
    fun oldServerJsonAnswerIsAcceptedAsNonStreamedReply() {
        streamMode = "json_fallback"
        val deltas = ArrayList<String>()
        val reply = client().streamChat("ola", requestId = "req-fallback", onDelta = { deltas.add(it) })
        assertEquals("Resposta normal.", reply.reply)
        assertEquals(listOf("Resposta normal."), deltas)
        assertFalse(reply.structured)
    }

    @Test
    fun stream404IsReportedAsUnsupportedAnd401AsUnauthorized() {
        streamMode = "http404"
        val unsupported = try {
            client().streamChat("ola", onDelta = {})
            null
        } catch (e: KairoApiException) {
            e
        }
        assertEquals("STREAM_UNSUPPORTED", unsupported!!.code)
        assertEquals(404, unsupported.httpStatus)

        val unauthorized = try {
            client("token-errado").streamChat("ola", onDelta = {})
            null
        } catch (e: KairoApiException) {
            e
        }
        assertEquals("UNAUTHORIZED", unauthorized!!.code)
        assertEquals(401, unauthorized.httpStatus)
    }

    @Test
    fun cancelledClientDoesNotOpenAStream() {
        val api = client()
        api.cancel()
        val error = try {
            api.streamChat("ola", onDelta = {})
            null
        } catch (e: KairoApiException) {
            e
        }
        assertEquals("CANCELLED", error!!.code)
        assertEquals(0, streamRequestCount)
    }

    @Test
    fun intentAndToolEndpointsParseStructuredCalls() {
        val intent = client().intent("acorda-me as 10:30")
        assertEquals("SET_ALARM", intent.intent)
        assertEquals("SET_ALARM", intent.toolName)
        assertEquals("10:30", intent.toolArguments["time"])
        assertEquals("false", intent.toolArguments["repeat"])

        val tool = client().selectTool("que horas sao", requestId = "tool-1")
        assertEquals("GET_TIME", tool.name)
        assertEquals("tool-1", tool.requestId)
    }

    @Test
    fun remoteTaskClientMethodsUsePairedTaskContract() {
        val api = client()
        val sent = api.sendRemoteTask("phone-b", "GET_BATTERY", emptyMap(), taskId = "task-1")
        assertEquals("task-1", sent.taskId)
        assertEquals("queued", sent.status)
        assertTrue(sent.targetOnline)
        val sendBody = JSONObject(lastBody ?: "{}")
        assertEquals("phone-b", sendBody.getString("target_device_id"))
        assertEquals("GET_BATTERY", sendBody.getString("tool"))

        val tasks = api.pollRemoteTasks()
        assertEquals(1, tasks.size)
        assertEquals("task-1", tasks[0].taskId)
        assertEquals("GET_BATTERY", tasks[0].tool)
        assertTrue(api.reportRemoteResult("task-1", "completed", "Bateria: 80%"))
        val history = api.remoteHistory()
        assertEquals(1, history.size)
        assertEquals("completed", history[0].status)
        assertTrue(history[0].targetOnline)
    }

    companion object {
        private lateinit var TEST_SSL: SSLContext

        @BeforeClass
        @JvmStatic
        fun setUpTls() {
            val password = "changeit".toCharArray()
            val keyStore = KeyStore.getInstance("PKCS12")
            KairoStreamClientTest::class.java.classLoader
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
            HttpsURLConnection.setDefaultSSLSocketFactory(TEST_SSL.socketFactory)
        }
    }
}
