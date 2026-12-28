package com.kairo.android.server

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.kairo.android.R

/**
 * Definicoes do servidor KAIRO (VPS). O token e escrito aqui, guardado cifrado,
 * e nunca voltou a ser mostrado no ecra.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var settings: ServerSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        settings = ServerSettings(this)

        val urlInput = findViewById<EditText>(R.id.serverUrlInput)
        val tokenInput = findViewById<EditText>(R.id.serverTokenInput)
        val saveButton = findViewById<Button>(R.id.saveServerButton)
        val testButton = findViewById<Button>(R.id.testServerButton)
        val result = findViewById<TextView>(R.id.serverResultText)

        urlInput.setText(settings.url())
        result.text = if (settings.hasToken()) "Token guardado." else "Token ainda não definido."

        saveButton.setOnClickListener {
            val url = urlInput.text.toString().trim()
            if (url.isNotBlank() && !HealthCheck.isAllowedBase(url.trimEnd('/'))) {
                result.text = "O endereço tem de começar por https://"
                return@setOnClickListener
            }
            settings.saveUrl(url)
            val token = tokenInput.text.toString()
            if (token.isNotBlank()) settings.saveToken(token)
            tokenInput.setText("")   // o token nao fica visivel no ecra
            result.text = "Guardado. " + (if (settings.hasToken()) "Token guardado." else "Sem token.")
        }

        testButton.setOnClickListener {
            val url = settings.url()
            if (url.isBlank()) {
                result.text = "Escreva e guarde primeiro o endereço do servidor."
                return@setOnClickListener
            }
            result.text = "A verificar..."
            Thread {
                val r = HealthCheck.run(url)
                settings.recordCheck(r.ok, r.latencyMs)
                runOnUiThread {
                    result.text = if (r.ok) "✔ ${r.message} (${r.latencyMs} ms)" else "✖ ${r.message}"
                }
            }.start()
        }
    }
}
