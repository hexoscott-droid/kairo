package com.kairo.android.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.kairo.android.voice.stt.SpeechRecognizerManager
import com.kairo.android.voice.tts.TextToSpeechManager

/**
 * Voz do KAIRO.
 * - Conversa continua: depois de cada resposta o microfone volta a abrir sozinho.
 *   Sai com a frase "para de ouvir" / "ate logo" ou tocando de novo no microfone.
 * - Nao ouve enquanto fala (evita eco). Tocar no microfone interrompe a fala.
 * - Comandos de controlo (velocidade, repetir, sair) sao reconhecidos por
 *   `commandParser` (cerebro Python, kairo_brain.voice_control), sem ir ao modelo.
 */
class VoiceController(
    context: Context,
    private val onStateChange: (String) -> Unit,
    private val onTranscript: (String) -> Unit,
    private val onReply: (String) -> Unit,
    private val commandParser: (String) -> String = { "NONE" }
) {
    private val stt = SpeechRecognizerManager(context)
    private val tts = TextToSpeechManager(context)
    private val main = Handler(Looper.getMainLooper())

    private var conversation = false
    private var speaking = false
    private var emptyListens = 0
    private var rate = 1.0f
    private var lastReply = ""
    private var brain: ((String) -> Pair<String, String>)? = null

    fun init() {
        tts.init { onStateChange("Pronto") }
    }

    fun isAvailable(): Boolean = stt.isAvailable()

    /** Toque no microfone: interrompe a fala se estiver a falar; senao liga/desliga a conversa. */
    fun pushToTalk(brainHandler: (String) -> Pair<String, String>) {
        brain = brainHandler
        if (speaking) {
            tts.stop()
            speaking = false
            conversation = true
            emptyListens = 0
            listen()
            return
        }
        if (conversation) {
            stopConversation("Conversa terminada, Senhor.")
            return
        }
        conversation = true
        emptyListens = 0
        listen()
    }

    private fun listen() {
        if (!stt.isAvailable()) {
            conversation = false
            onStateChange("STT indisponivel neste dispositivo")
            return
        }
        onStateChange("A ouvir...")
        stt.startListening(
            onResult = { text ->
                emptyListens = 0
                main.post {
                    onTranscript(text)
                    handle(text)
                }
            },
            onError = { err ->
                main.post {
                    if (conversation && isSilence(err) && emptyListens < MAX_EMPTY_LISTENS) {
                        emptyListens++
                        listen()
                    } else {
                        conversation = false
                        onStateChange(
                            if (isSilence(err)) "Fico à espera. Toque no microfone para continuar."
                            else "Erro STT: $err"
                        )
                    }
                }
            },
            onPartial = { p -> main.post { onStateChange("A ouvir: $p") } }
        )
    }

    private fun handle(text: String) {
        when (commandParser(text)) {
            "STOP_CONVERSATION" -> stopConversation("Certo, Senhor.")
            "SLOWER" -> {
                rate = maxOf(0.5f, rate * 0.8f)
                tts.setRate(rate)
                speakThenListen("Certo, mais devagar.")
            }
            "FASTER" -> {
                rate = minOf(2.0f, rate * 1.25f)
                tts.setRate(rate)
                speakThenListen("Certo, mais depressa.")
            }
            "REPEAT" -> speakThenListen(lastReply.ifBlank { "Ainda não disse nada, Senhor." })
            else -> {
                val handler = brain ?: return
                // o cerebro pode chamar servicos de rede: nunca na thread principal
                Thread {
                    val (kind, reply) = handler(text)
                    main.post {
                        lastReply = reply
                        onReply("[$kind] $reply")
                        speakThenListen(reply)
                    }
                }.start()
            }
        }
    }

    private fun stopConversation(message: String) {
        conversation = false
        stt.stopListening()   // se estava a ouvir, para a escuta
        speak(message)
    }

    /** Fala sem abrir o microfone automaticamente (usado pelo teclado e pelas saudacoes). */
    fun speak(text: String) {
        if (text.isBlank()) {
            onStateChange("Pronto")
            return
        }
        speaking = true
        onStateChange("A falar...")
        tts.speak(text) { main.post { finishSpeaking() } }
    }

    private fun speakThenListen(text: String) {
        if (text.isBlank()) {
            finishSpeaking()
            return
        }
        speak(text)
    }

    private fun finishSpeaking() {
        speaking = false
        if (conversation) {
            listen()
        } else {
            onStateChange("Pronto")
        }
    }

    private fun isSilence(err: String): Boolean =
        err.contains("nao percebi") || err.contains("sem fala") || err.contains("sem resultado")

    fun destroy() {
        conversation = false
        stt.destroy()
        tts.destroy()
    }

    companion object {
        private const val MAX_EMPTY_LISTENS = 3
    }
}
