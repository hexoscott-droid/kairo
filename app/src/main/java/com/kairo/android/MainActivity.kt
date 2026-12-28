package com.kairo.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.kairo.android.control.ActionDispatcher
import com.kairo.android.control.actions.DeviceSnapshot
import com.kairo.android.control.permissions.PermissionGuard
import com.kairo.android.memory.EncryptedMemoryBridge
import com.kairo.android.server.ServerSettings
import com.kairo.android.server.SettingsActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.kairo.android.voice.VoiceController
import android.content.Intent
import android.util.Base64
import android.util.Log
import org.json.JSONObject

data class BrainResult(
    val kind: String,
    val text: String,
    val action: String,
    val params: String
)

class MainActivity : AppCompatActivity() {

    private lateinit var input: EditText
    private lateinit var output: TextView
    private lateinit var status: TextView
    private lateinit var sendButton: Button
    private lateinit var micButton: Button
    private lateinit var voice: VoiceController
    private lateinit var dispatcher: ActionDispatcher
    private lateinit var guard: PermissionGuard
    private lateinit var memory: EncryptedMemoryBridge
    private lateinit var serverSettings: ServerSettings
    private lateinit var serverStatus: TextView

    private val REQ_PERMISSIONS = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(this))
        }
        setContentView(R.layout.activity_main)

        input = findViewById(R.id.inputText)
        output = findViewById(R.id.outputText)
        status = findViewById(R.id.statusText)
        sendButton = findViewById(R.id.sendButton)
        micButton = findViewById(R.id.micButton)

        dispatcher = ActionDispatcher(this)
        guard = PermissionGuard(this)
        memory = EncryptedMemoryBridge(this)
        serverSettings = ServerSettings(this)
        serverStatus = findViewById(R.id.serverStatusText)
        findViewById<Button>(R.id.serverSettingsButton).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        voice = VoiceController(
            context = this,
            onStateChange = { s -> runOnUiThread { status.text = s } },
            onTranscript = { t -> runOnUiThread { input.setText(t) } },
            onReply = { r -> runOnUiThread { output.text = r } },
            commandParser = { t -> voiceCommand(t) }
        )
        voice.init()

        sendButton.setOnClickListener {
            val text = input.text.toString()
            if (text.isBlank()) return@setOnClickListener
            processText(text)
            input.setText("")
        }

        micButton.setOnClickListener {
            if (guard.isGranted(Manifest.permission.RECORD_AUDIO)) {
                voice.pushToTalk { text ->
                    val result = callBrain(text)
                    executeAndGetReply(result)
                }
            } else {
                requestMissingPermissions()
            }
        }

        requestMissingPermissions()
        handleDebugIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (::serverStatus.isInitialized) serverStatus.text = serverStatusText()
    }

    /** Comandos de controlo da voz (velocidade, repetir, sair), reconhecidos pelo cerebro Python. */
    private fun voiceCommand(text: String): String = try {
        Python.getInstance().getModule("kairo_brain.voice_control")
            .callAttr("parse", text).toString()
    } catch (e: Exception) {
        "NONE"
    }

    /** Estado real: so "ligado" depois de uma verificacao bem-sucedida. */
    private fun serverStatusText(): String {
        if (!serverSettings.isConfigured()) return "Servidor: não configurado"
        val last = serverSettings.lastCheck() ?: return "Servidor: configurado, ainda não verificado"
        val hora = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(last.atMillis))
        return if (last.ok) {
            "Servidor: ligado (verificado às $hora, ${last.latencyMs} ms)"
        } else {
            "Servidor: sem resposta (última tentativa às $hora)"
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDebugIntent(intent)
    }

    /**
     * Modo de teste por ADB (apenas builds DEBUG). Exemplo:
     *   adb shell am start -n com.kairo.android/.MainActivity --es kairo_debug_b64 <base64> --es kairo_debug_id T01
     * O resultado sai no logcat com a etiqueta KAIRO-TEST. Uma builds de release ignora isto.
     */
    private fun handleDebugIntent(i: Intent?) {
        if (!BuildConfig.DEBUG || i == null) return
        val b64 = i.getStringExtra("kairo_debug_b64") ?: return
        val id = i.getStringExtra("kairo_debug_id") ?: "-"
        val text = try {
            String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
        } catch (e: IllegalArgumentException) {
            Log.i("KAIRO-TEST", "id=$id kind=ERROR action= text=base64 invalido")
            return
        }
        i.removeExtra("kairo_debug_b64")   // nao repetir se a Activity for recriada
        Thread {
            val result = callBrain(text)
            val (kind, reply) = executeAndGetReply(result)
            Log.i(
                "KAIRO-TEST",
                "id=$id kind=$kind action=${result.action} text=${reply.replace("\n", " ")}"
            )
            runOnUiThread {
                input.setText(text)
                output.text = "[$kind] $reply"
            }
        }.start()
    }

    private fun requestMissingPermissions() {
        val missing = guard.missingRuntimePermissions()
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQ_PERMISSIONS)
        }
    }

    /** Processa o texto em segundo plano (o servidor de noticias pode demorar). */
    private fun processText(text: String) {
        Thread {
            val result = callBrain(text)
            val (kind, reply) = executeAndGetReply(result)
            runOnUiThread {
                output.text = "[$kind] $reply"
                voice.speak(reply)
            }
        }.start()
    }

    private fun executeAndGetReply(result: BrainResult): Pair<String, String> {
        if (result.action.isEmpty()) {
            return Pair(result.kind, result.text)
        }
        val params = try {
            JSONObject(result.params)
        } catch (e: Exception) {
            JSONObject()
        }
        val exec = dispatcher.execute(result.action, params)
        return exec.fold(
            onSuccess = { msg -> Pair("SPEAK", msg) },
            onFailure = { e -> Pair("ERROR", "Nao consegui, Senhor: ${e.message ?: "erro"}") }
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSIONS) {
            val denied = permissions.indices.filter {
                grantResults.getOrNull(it) != PackageManager.PERMISSION_GRANTED
            }.map { permissions[it] }
            status.text = if (denied.isEmpty()) "Permissoes concedidas."
                          else "Sem permissao: ${denied.joinToString { it.substringAfterLast('.') }}"
        }
    }

    private fun callBrain(text: String): BrainResult {
        return try {
            val py = Python.getInstance()
            val pipeline = py.getModule("kairo_brain.pipeline")
            val snapshot = DeviceSnapshot.build(this).toString()
            // Servidor VPS: vazio = so local. O token nunca sai daqui para logs.
            val result = pipeline.callAttr(
                "handle_for_android", text, this.filesDir.absolutePath, snapshot, memory,
                serverSettings.url(), serverSettings.token()
            )
            BrainResult(
                kind = result.callAttr("get", "kind")?.toString() ?: "?",
                text = result.callAttr("get", "text")?.toString() ?: "",
                action = result.callAttr("get", "action")?.toString() ?: "",
                params = result.callAttr("get", "params")?.toString() ?: "{}"
            )
        } catch (e: Exception) {
            BrainResult("ERROR", "Falha: ${e.message}", "", "{}")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        voice.destroy()
    }
}
