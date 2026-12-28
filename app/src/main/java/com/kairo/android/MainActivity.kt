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
import com.kairo.android.voice.VoiceController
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

        voice = VoiceController(
            context = this,
            onStateChange = { s -> runOnUiThread { status.text = s } },
            onTranscript = { t -> runOnUiThread { input.setText(t) } },
            onReply = { r -> runOnUiThread { output.text = r } }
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
            val result = pipeline.callAttr(
                "handle_for_android", text, this.filesDir.absolutePath, snapshot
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
