package com.kairo.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.kairo.android.control.ActionDispatcher
import com.kairo.android.voice.VoiceController

data class BrainResult(
    val kind: String,
    val text: String,
    val action: String,
    val target: String
)

class MainActivity : AppCompatActivity() {

    private lateinit var input: EditText
    private lateinit var output: TextView
    private lateinit var status: TextView
    private lateinit var sendButton: Button
    private lateinit var micButton: Button
    private lateinit var voice: VoiceController
    private lateinit var dispatcher: ActionDispatcher

    private val REQ_RECORD_AUDIO = 1001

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
            if (hasAudioPermission()) {
                voice.pushToTalk { text ->
                    val result = callBrain(text)
                    executeAndGetReply(result)
                }
            } else {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.RECORD_AUDIO),
                    REQ_RECORD_AUDIO
                )
            }
        }
    }

    private fun processText(text: String) {
        val result = callBrain(text)
        val (kind, reply) = executeAndGetReply(result)
        output.text = "[$kind] $reply"
        voice.speak(reply)
    }

    private fun executeAndGetReply(result: BrainResult): Pair<String, String> {
        if (result.action.isEmpty()) {
            return Pair(result.kind, result.text)
        }
        // Query action (no target needed)
        if (result.action.startsWith("GET_")) {
            val exec = dispatcher.execute(result.action, "")
            return if (exec.isSuccess) {
                Pair("SPEAK", exec.getOrNull() ?: "sem resultado")
            } else {
                Pair("ERROR", exec.exceptionOrNull()?.message ?: "erro")
            }
        }
        // Action with target
        if (result.target.isEmpty()) {
            return Pair(result.kind, result.text)
        }
        val exec = dispatcher.execute(result.action, result.target)
        return if (exec.isSuccess) {
            Pair(result.kind, result.text)
        } else {
            Pair(
                "ERROR",
                "Nao consegui, Senhor: ${exec.exceptionOrNull()?.message ?: "erro"}"
            )
        }
    }

    private fun hasAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RECORD_AUDIO && grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            status.text = "Permissao concedida. Toca no microfone."
        } else {
            status.text = "Permissao de microfone necessaria."
        }
    }

    private fun callBrain(text: String): BrainResult {
        return try {
            val py = Python.getInstance()
            val pipeline = py.getModule("kairo_brain.pipeline")
            val filesDir = this.filesDir.absolutePath
            val result = pipeline.callAttr("handle_for_android", text, filesDir)
            val kind = result.callAttr("get", "kind")?.toString() ?: "?"
            val reply = result.callAttr("get", "text")?.toString() ?: ""
            val action = result.callAttr("get", "action")?.toString() ?: ""
            val target = result.callAttr("get", "target")?.toString() ?: ""
            BrainResult(kind, reply, action, target)
        } catch (e: Exception) {
            BrainResult("ERROR", "Falha: ${e.message}", "", "")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        voice.destroy()
    }
}
