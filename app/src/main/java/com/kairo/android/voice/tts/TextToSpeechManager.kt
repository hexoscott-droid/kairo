package com.kairo.android.voice.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

class TextToSpeechManager(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingText: String? = null
    private var pendingOnDone: (() -> Unit)? = null
    private var onDoneCallback: (() -> Unit)? = null

    fun init(onReady: () -> Unit) {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale("pt", "PT"))
                if (result == TextToSpeech.LANG_MISSING_DATA ||
                    result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    Log.w("KAIRO-TTS", "pt-PT nao disponivel, a usar default")
                    tts?.setLanguage(Locale.getDefault())
                }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        onDoneCallback?.invoke()
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        onDoneCallback?.invoke()
                    }
                })
                ready = true
                onReady()
                pendingText?.let { speak(it, pendingOnDone) }
                pendingText = null
                pendingOnDone = null
            } else {
                Log.e("KAIRO-TTS", "Falha ao iniciar TTS (status=$status)")
            }
        }
    }

    fun speak(text: String, onDone: (() -> Unit)? = null) {
        if (!ready) {
            pendingText = text
            pendingOnDone = onDone
            return
        }
        onDoneCallback = onDone
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), "kairo-${System.currentTimeMillis()}")
    }

    fun stop() {
        tts?.stop()
    }

    /** Velocidade da fala (1.0 = normal). Aplica-se ao proximo trecho falado. */
    fun setRate(rate: Float) {
        tts?.setSpeechRate(rate)
    }

    fun destroy() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }
}
