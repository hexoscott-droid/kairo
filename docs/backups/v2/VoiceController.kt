package com.kairo.android.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.kairo.android.voice.stt.SpeechRecognizerManager
import com.kairo.android.voice.tts.TextToSpeechManager

class VoiceController(
    context: Context,
    private val onStateChange: (String) -> Unit,
    private val onTranscript: (String) -> Unit,
    private val onReply: (String) -> Unit
) {
    private val stt = SpeechRecognizerManager(context)
    private val tts = TextToSpeechManager(context)
    private val main = Handler(Looper.getMainLooper())

    fun init() {
        tts.init {
            onStateChange("Pronto")
        }
    }

    fun isAvailable(): Boolean = stt.isAvailable()

    fun pushToTalk(brainHandler: (String) -> Pair<String, String>) {
        if (!stt.isAvailable()) {
            onStateChange("STT indisponivel neste dispositivo")
            return
        }
        onStateChange("A ouvir...")
        stt.startListening(
            onResult = { text ->
                onTranscript(text)
                onStateChange("A pensar...")
                val (kind, reply) = brainHandler(text)
                onReply("[$kind] $reply")
                speak(reply)
            },
            onError = { err ->
                onStateChange("Erro STT: $err")
            },
            onPartial = { partial ->
                onStateChange("A ouvir: $partial")
            }
        )
    }

    fun speak(text: String) {
        if (text.isBlank()) {
            onStateChange("Pronto")
            return
        }
        onStateChange("A falar...")
        tts.speak(text) {
            main.post { onStateChange("Pronto") }
        }
    }

    fun destroy() {
        stt.destroy()
        tts.destroy()
    }
}
