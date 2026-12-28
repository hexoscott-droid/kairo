package com.kairo.android.voice.tts

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.kairo.android.voice.VoiceOutput
import java.util.Locale

class TextToSpeechManager(private val context: Context) : VoiceOutput {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingText: String? = null
    private var pendingOnDone: (() -> Unit)? = null
    private var onDoneCallback: (() -> Unit)? = null
    private var currentUtteranceId: String? = null
    private var utteranceCounter = 0
    private var speechRate = 1.0f
    private val main = Handler(Looper.getMainLooper())

    override fun init(onReady: () -> Unit) {
        if (tts != null) return
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                selectPortugueseLocale()
                tts?.setSpeechRate(speechRate)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        finishUtterance(utteranceId)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        finishUtterance(utteranceId)
                    }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        // Stopped by the user: do not resume listening from here.
                    }
                })
                ready = true
                onReady()
                val text = pendingText
                val done = pendingOnDone
                pendingText = null
                pendingOnDone = null
                if (text != null) speak(text, done)
            } else {
                Log.e("KAIRO-TTS", "Falha ao iniciar TTS (status=$status)")
            }
        }
    }

    private fun selectPortugueseLocale() {
        val candidates = listOf(
            Locale("pt", "MZ"),
            Locale("pt", "PT"),
            Locale("pt")
        )
        for (locale in candidates) {
            val available = tts?.isLanguageAvailable(locale) ?: continue
            if (available >= TextToSpeech.LANG_AVAILABLE) {
                tts?.setLanguage(locale)
                Log.d("KAIRO-TTS", "Idioma TTS: $locale")
                return
            }
        }
        Log.w("KAIRO-TTS", "Portugues nao disponivel, a usar idioma padrao")
        tts?.setLanguage(Locale.getDefault())
    }

    private fun finishUtterance(utteranceId: String?) {
        main.post {
            if (utteranceId != null && utteranceId == currentUtteranceId) {
                val callback = onDoneCallback
                onDoneCallback = null
                currentUtteranceId = null
                callback?.invoke()
            }
        }
    }

    fun isSpeaking(): Boolean = currentUtteranceId != null

    override fun setRate(rate: Float) {
        speechRate = rate.coerceIn(0.5f, 2.0f)
        try {
            tts?.setSpeechRate(speechRate)
        } catch (_: Exception) {
            // TTS not ready yet; applied when it initializes.
        }
    }

    override fun speak(text: String, onDone: (() -> Unit)?) {
        if (!ready) {
            pendingText = text
            pendingOnDone = onDone
            return
        }
        if (text.isBlank()) {
            onDone?.invoke()
            return
        }
        onDoneCallback = onDone
        val id = "kairo-${++utteranceCounter}"
        currentUtteranceId = id
        val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id)
        if (result == TextToSpeech.ERROR) {
            currentUtteranceId = null
            onDoneCallback = null
            onDone?.invoke()
        }
    }

    override fun stop() {
        pendingText = null
        pendingOnDone = null
        onDoneCallback = null
        currentUtteranceId = null
        try {
            tts?.stop()
        } catch (_: Exception) {
            // Ignore.
        }
    }

    override fun destroy() {
        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
            // Ignore.
        }
        tts = null
        ready = false
    }
}
