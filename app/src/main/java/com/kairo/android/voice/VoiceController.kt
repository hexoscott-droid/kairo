package com.kairo.android.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.SpeechRecognizer
import com.kairo.android.voice.stt.SpeechRecognizerManager
import com.kairo.android.voice.tts.TextToSpeechManager

/**
 * Continuous voice session:
 * tap once -> listen -> detect pause -> think -> speak -> listen again.
 * The session ends only by the main button or a spoken end command.
 */
class VoiceController(
    context: Context,
    private val onStateChange: (String) -> Unit,
    private val onTranscript: (String) -> Unit
) {
    private val stt = SpeechRecognizerManager(context)
    private val tts = TextToSpeechManager(context)
    private val main = Handler(Looper.getMainLooper())

    private var onUtteranceHandler: ((String) -> Unit)? = null
    private var sessionActive = false
    private var awaitingReply = false
    private var sessionGeneration = 0
    private var listenGeneration = 0
    private var consecutiveErrors = 0

    val isSessionActive: Boolean get() = sessionActive

    fun init() {
        tts.init {
            if (!sessionActive) onStateChange("Pronto")
        }
    }

    fun isAvailable(): Boolean = stt.isAvailable()

    fun startSession(onUtterance: (String) -> Unit) {
        sessionGeneration++
        listenGeneration++
        sessionActive = true
        awaitingReply = false
        consecutiveErrors = 0
        onUtteranceHandler = onUtterance
        tts.stop()
        beginListening()
    }

    fun endSession(stateText: String = "Sessao terminada.") {
        sessionActive = false
        awaitingReply = false
        sessionGeneration++
        listenGeneration++
        onUtteranceHandler = null
        stt.cancel()
        tts.stop()
        onStateChange(stateText)
    }

    private fun beginListening() {
        val session = sessionGeneration
        val listen = ++listenGeneration
        awaitingReply = false
        if (!sessionActive || session != sessionGeneration) return
        if (!stt.isAvailable()) {
            onStateChange("Reconhecimento de voz indisponivel neste dispositivo.")
            return
        }
        onStateChange("A ouvir...")
        stt.startListening(
            onResult = { text ->
                if (!sessionActive || session != sessionGeneration || listen != listenGeneration) {
                    // Stale result after cancel or session end.
                } else {
                    awaitingReply = true
                    consecutiveErrors = 0
                    onTranscript(text)
                    onStateChange("A pensar...")
                    onUtteranceHandler?.invoke(text)
                }
            },
            onError = { code, message ->
                if (!sessionActive || session != sessionGeneration || listen != listenGeneration) {
                    // Stale error after cancel or session end.
                } else {
                    consecutiveErrors++
                    handleListenError(code, message, session, listen)
                }
            },
            onPartial = { partial ->
                if (sessionActive && session == sessionGeneration &&
                    listen == listenGeneration && !awaitingReply
                ) {
                    onStateChange("A ouvir: $partial")
                }
            }
        )
    }

    private fun handleListenError(
        code: Int,
        message: String,
        session: Int,
        listen: Int
    ) {
        when (code) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                if (consecutiveErrors >= MAX_SILENT_ERRORS) {
                    endSession("Sessao terminada por falta de fala.")
                    return
                }
                onStateChange("Nao percebi. Pode repetir.")
                scheduleRestart(session, listen, 700L)
            }
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                endSession("Permissao de microfone necessaria.")
            }
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER -> {
                if (consecutiveErrors >= MAX_TOTAL_ERRORS) {
                    endSession("Nao consegui usar o microfone. Sessao terminada.")
                    return
                }
                onStateChange("A reiniciar microfone...")
                scheduleRestart(session, listen, 600L)
            }
            else -> {
                if (consecutiveErrors >= MAX_TOTAL_ERRORS) {
                    endSession("Erro de voz. Sessao terminada.")
                    return
                }
                onStateChange("Erro de voz: $message")
                scheduleRestart(session, listen, 900L)
            }
        }
    }

    private fun scheduleRestart(session: Int, listen: Int, delayMs: Long) {
        main.postDelayed({
            if (sessionActive && session == sessionGeneration && listen == listenGeneration) {
                beginListening()
            }
        }, delayMs)
    }

    private fun speakAndResume(text: String) {
        if (!sessionActive) {
            speakOnce(text)
            return
        }
        val session = sessionGeneration
        awaitingReply = true
        listenGeneration++
        onStateChange("A falar...")
        tts.speak(text) {
            main.post {
                if (sessionActive && session == sessionGeneration && awaitingReply) {
                    onStateChange("Pronto")
                    beginListening()
                }
            }
        }
    }

    private fun speakOnce(text: String) {
        if (text.isBlank()) {
            onStateChange("Pronto")
            return
        }
        onStateChange("A falar...")
        tts.speak(text) {
            main.post { onStateChange("Pronto") }
        }
    }

    /** Speak a final reply. In an active session, listen again afterwards. */
    fun reply(text: String) {
        if (text.isBlank()) {
            if (sessionActive) beginListening() else onStateChange("Pronto")
            return
        }
        if (sessionActive) speakAndResume(text) else speakOnce(text)
    }

    /** Repeat the last reply, then resume listening if a session is active. */
    fun repeatReply(text: String) {
        reply(text)
    }

    /**
     * Stop the current KAIRO speech and listen again when a session is active.
     * This is the user interrupting the assistant, not cancelling a request.
     */
    fun interruptSpeaking() {
        tts.stop()
        if (sessionActive) {
            awaitingReply = false
            beginListening()
        } else {
            onStateChange("Pronto")
        }
    }

    /**
     * Called when a pending network request was cancelled. If the voice
     * session is still active, start listening again.
     */
    fun resumeAfterCancel() {
        if (sessionActive && awaitingReply) {
            awaitingReply = false
            onStateChange("Pedido cancelado. A ouvir...")
            beginListening()
        } else if (!sessionActive) {
            onStateChange("Pedido cancelado.")
        }
    }

    fun destroy() {
        sessionActive = false
        sessionGeneration++
        listenGeneration++
        stt.destroy()
        tts.destroy()
    }

    companion object {
        private const val MAX_SILENT_ERRORS = 3
        private const val MAX_TOTAL_ERRORS = 3
    }
}
