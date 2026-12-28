package com.kairo.android.voice

import android.content.Context
import com.kairo.android.voice.stt.SpeechRecognizerManager
import com.kairo.android.voice.tts.TextToSpeechManager

/**
 * Continuous voice session:
 * tap once -> listen -> detect pause -> think -> speak -> listen again.
 * The session ends only by the main button or a spoken end command.
 *
 * Recognition, speech and scheduling are injected so the session logic can
 * be tested without Android. No two replies are spoken at the same time:
 * a new reply stops the previous utterance and stale completion callbacks
 * are ignored.
 */
class VoiceController(
    private val stt: VoiceInput,
    private val tts: VoiceOutput,
    private val scheduler: VoiceScheduler,
    private val onStateChange: (String) -> Unit,
    private val onTranscript: (String) -> Unit,
    private val onTiming: (String, Long) -> Unit = { _, _ -> },
    private val now: () -> Long = { System.nanoTime() }
) {
    constructor(
        context: Context,
        onStateChange: (String) -> Unit,
        onTranscript: (String) -> Unit,
        onTiming: (String, Long) -> Unit = { _, _ -> }
    ) : this(
        stt = SpeechRecognizerManager(context),
        tts = TextToSpeechManager(context),
        scheduler = MainThreadScheduler(),
        onStateChange = onStateChange,
        onTranscript = onTranscript,
        onTiming = onTiming
    )

    private var onUtteranceHandler: ((String) -> Unit)? = null
    private var sessionActive = false
    private var awaitingReply = false
    private var sessionGeneration = 0
    private var listenGeneration = 0
    private var speakGeneration = 0
    private var consecutiveErrors = 0
    private var listenStartedAt = 0L
    private var speakStartedAt = 0L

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
        speakGeneration++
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
        speakGeneration++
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
        listenStartedAt = now()
        onStateChange("A ouvir...")
        stt.startListening(
            onResult = { text ->
                if (!sessionActive || session != sessionGeneration || listen != listenGeneration) {
                    // Stale result after cancel or session end.
                } else {
                    onTiming("stt", elapsedMs(listenStartedAt))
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
            ERROR_NO_MATCH,
            ERROR_SPEECH_TIMEOUT -> {
                if (consecutiveErrors >= MAX_SILENT_ERRORS) {
                    endSession("Sessao terminada por falta de fala.")
                    return
                }
                onStateChange("Nao percebi. Pode repetir.")
                scheduleRestart(session, listen, 700L)
            }
            ERROR_INSUFFICIENT_PERMISSIONS -> {
                endSession("Permissao de microfone necessaria.")
            }
            ERROR_AUDIO,
            ERROR_CLIENT,
            ERROR_RECOGNIZER_BUSY,
            ERROR_NETWORK,
            ERROR_NETWORK_TIMEOUT,
            ERROR_SERVER -> {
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
        scheduler.postDelayed(delayMs) {
            if (sessionActive && session == sessionGeneration && listen == listenGeneration) {
                beginListening()
            }
        }
    }

    private fun speakAndResume(text: String) {
        if (!sessionActive) {
            speakOnce(text)
            return
        }
        val session = sessionGeneration
        awaitingReply = true
        listenGeneration++
        val speak = ++speakGeneration
        tts.stop()
        onStateChange("A falar...")
        speakStartedAt = now()
        tts.speak(text) {
            scheduler.post {
                if (!sessionActive || session != sessionGeneration || speak != speakGeneration) {
                    return@post
                }
                onTiming("tts", elapsedMs(speakStartedAt))
                awaitingReply = false
                onStateChange("Pronto")
                beginListening()
            }
        }
    }

    private fun speakOnce(text: String) {
        if (text.isBlank()) {
            onStateChange("Pronto")
            return
        }
        val speak = ++speakGeneration
        tts.stop()
        onStateChange("A falar...")
        speakStartedAt = now()
        tts.speak(text) {
            scheduler.post {
                if (speak != speakGeneration) return@post
                onTiming("tts", elapsedMs(speakStartedAt))
                onStateChange("Pronto")
            }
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
        speakGeneration++
        tts.stop()
        if (sessionActive) {
            awaitingReply = false
            listenGeneration++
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
            listenGeneration++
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
        speakGeneration++
        stt.destroy()
        tts.destroy()
    }

    private fun elapsedMs(startedAt: Long): Long =
        if (now() >= startedAt) (now() - startedAt) / 1_000_000L else 0L

    companion object {
        private const val MAX_SILENT_ERRORS = 3
        private const val MAX_TOTAL_ERRORS = 3

        // Values from android.speech.SpeechRecognizer, duplicated so this
        // class has no Android dependency in JVM tests.
        private const val ERROR_NETWORK_TIMEOUT = 1
        private const val ERROR_NETWORK = 2
        private const val ERROR_AUDIO = 3
        private const val ERROR_SERVER = 4
        private const val ERROR_CLIENT = 5
        private const val ERROR_SPEECH_TIMEOUT = 6
        private const val ERROR_NO_MATCH = 7
        private const val ERROR_RECOGNIZER_BUSY = 8
        private const val ERROR_INSUFFICIENT_PERMISSIONS = 9
    }
}
