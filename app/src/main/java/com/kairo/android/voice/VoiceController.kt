package com.kairo.android.voice

import android.content.Context
import com.kairo.android.control.ActionPolicy
import com.kairo.android.voice.stt.SpeechRecognizerManager
import com.kairo.android.voice.tts.TextToSpeechManager

/**
 * Continuous voice session:
 * tap once -> listen -> detect pause -> think -> speak -> listen again.
 * The session ends only by the main button, a spoken end command or a
 * foreground-service stop.
 *
 * Recognition, speech and scheduling are injected so the session logic can
 * be tested without Android. No two replies are spoken at the same time:
 * a new reply stops the previous utterance and stale completion callbacks
 * are ignored. While KAIRO speaks, an optional second recognizer listens for
 * the user; recognised words that are not an echo of KAIRO's own speech stop
 * the speech immediately and are handled as the next user turn.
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
    private var speaking = false
    private var sessionGeneration = 0
    private var listenGeneration = 0
    private var speakGeneration = 0
    private var consecutiveErrors = 0
    private var listenStartedAt = 0L
    private var speakStartedAt = 0L
    private var lastReplyText = ""

    val isSessionActive: Boolean get() = sessionActive

    fun init() {
        tts.init {
            if (!sessionActive) onStateChange("Pronto")
        }
    }

    fun isAvailable(): Boolean = stt.isAvailable()

    /** User preference: 0.5 (slow) to 2.0 (fast). */
    fun setSpeechRate(rate: Float) {
        tts.setRate(rate.coerceIn(0.5f, 2.0f))
    }

    fun startSession(onUtterance: (String) -> Unit) {
        sessionGeneration++
        listenGeneration++
        speakGeneration++
        sessionActive = true
        awaitingReply = false
        speaking = false
        consecutiveErrors = 0
        onUtteranceHandler = onUtterance
        stt.stopBargeIn()
        tts.stop()
        beginListening()
    }

    fun endSession(stateText: String = "Sessao terminada.") {
        sessionActive = false
        awaitingReply = false
        speaking = false
        sessionGeneration++
        listenGeneration++
        speakGeneration++
        onUtteranceHandler = null
        stt.stopBargeIn()
        stt.cancel()
        tts.stop()
        onStateChange(stateText)
    }

    private fun beginListening() {
        val session = sessionGeneration
        val listen = ++listenGeneration
        awaitingReply = false
        speaking = false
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
        speaking = true
        stt.stopBargeIn()
        tts.stop()
        onStateChange("A falar...")
        speakStartedAt = now()
        tts.speak(text) {
            scheduler.post {
                if (!sessionActive || session != sessionGeneration || speak != speakGeneration) {
                    return@post
                }
                speaking = false
                stt.stopBargeIn()
                onTiming("tts", elapsedMs(speakStartedAt))
                awaitingReply = false
                onStateChange("Pronto")
                beginListening()
            }
        }
        if (sessionActive && session == sessionGeneration && speak == speakGeneration &&
            speaking && text.isNotBlank()
        ) {
            startBargeIn(session, speak, text)
        }
    }

    private fun startBargeIn(session: Int, speak: Int, spokenText: String) {
        stt.startBargeIn { candidate ->
            if (!speaking || !sessionActive || session != sessionGeneration ||
                speak != speakGeneration
            ) {
                // Stale callback after the reply finished or was interrupted.
            } else if (looksLikeEcho(candidate, spokenText)) {
                // KAIRO heard its own voice; keep speaking.
            } else {
                // The user started speaking: stop speech immediately and treat
                // the recognised words as the next user turn.
                speaking = false
                speakGeneration++
                stt.stopBargeIn()
                tts.stop()
                awaitingReply = true
                listenGeneration++
                consecutiveErrors = 0
                onTranscript(candidate)
                onStateChange("A pensar...")
                onUtteranceHandler?.invoke(candidate)
            }
        }
    }

    private fun speakOnce(text: String) {
        if (text.isBlank()) {
            onStateChange("Pronto")
            return
        }
        speaking = false
        stt.stopBargeIn()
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
        lastReplyText = text
        if (sessionActive) speakAndResume(text) else speakOnce(text)
    }

    /**
     * Short status speech while a slow VPS request is still running. It does
     * not start listening and is replaced cleanly by the final reply.
     */
    fun speakProgress(text: String) {
        if (text.isBlank()) return
        speaking = false
        stt.stopBargeIn()
        val speak = ++speakGeneration
        tts.stop()
        onStateChange("A falar...")
        speakStartedAt = now()
        tts.speak(text) {
            scheduler.post {
                if (speak != speakGeneration) return@post
                onTiming("tts", elapsedMs(speakStartedAt))
                onStateChange(if (sessionActive) "A pensar..." else "Pronto")
            }
        }
    }

    /** Repeat the last reply, then resume listening if a session is active. */
    fun repeatReply(text: String) {
        reply(text)
    }

    /** Continue after the user stopped KAIRO's speech (from the beginning). */
    fun continueSpeaking() {
        if (lastReplyText.isBlank()) {
            onStateChange("Nao ha resposta para continuar.")
            return
        }
        reply(lastReplyText)
    }

    /**
     * Stop the current KAIRO speech and listen again when a session is active.
     * This is the user interrupting the assistant, not cancelling a request.
     */
    fun interruptSpeaking() {
        speaking = false
        speakGeneration++
        stt.stopBargeIn()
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
        awaitingReply = false
        speaking = false
        sessionGeneration++
        listenGeneration++
        speakGeneration++
        stt.stopBargeIn()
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

        /**
         * True when the candidate text is only KAIRO's own speech picked up
         * by the microphone. At most a quarter of meaningful words may be new.
         */
        fun looksLikeEcho(candidate: String, spoken: String): Boolean {
            val c = ActionPolicy.normalize(candidate)
            val s = ActionPolicy.normalize(spoken)
            if (c.isEmpty()) return true
            if (s.isEmpty()) return false
            if (s.contains(c)) return true
            val spokenWords = s.split(" ").filter { it.length > 1 }.toSet()
            val words = c.split(" ").filter { it.length > 1 }
            if (words.isEmpty()) return false
            val novel = words.count { it !in spokenWords }
            return novel <= words.size / 4
        }
    }
}
