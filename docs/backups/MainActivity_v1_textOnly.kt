package com.kairo.android

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

class MainActivity : AppCompatActivity() {

    private lateinit var input: EditText
    private lateinit var output: TextView
    private lateinit var button: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(this))
        }
        setContentView(R.layout.activity_main)

        input = findViewById(R.id.inputText)
        output = findViewById(R.id.outputText)
        button = findViewById(R.id.sendButton)

        button.setOnClickListener {
            val text = input.text.toString()
            if (text.isBlank()) return@setOnClickListener
            output.text = callBrain(text)
            input.setText("")
        }
    }

    private fun callBrain(text: String): String {
        return try {
            val py = Python.getInstance()
            val pipeline = py.getModule("kairo_brain.pipeline")
            val result = pipeline.callAttr("handle_for_android", text)
            val kind = result.callAttr("get", "kind")?.toString() ?: "?"
            val reply = result.callAttr("get", "text")?.toString() ?: ""
            "[$kind] $reply"
        } catch (e: Exception) {
            "ERROR: ${e.message}"
        }
    }
}
