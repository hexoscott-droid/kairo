package com.kairo.android.voice.stt

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.kairo.android.voice.VoiceInput

class SpeechRecognizerManager(private val context: Context) : VoiceInput {
    private data class Callbacks(
        val onResult: (String) -> Unit,
        val onError: (Int, String) -> Unit,
        val onPartial: (String) -> Unit
    )

    private var recognizer: SpeechRecognizer? = null
    private var isListening = false
    private var useOnDevice = false
    private var fallbackAttempted = false
    private var callbacks: Callbacks? = null

    private fun createRecognizer(onDevice: Boolean): SpeechRecognizer {
        return if (onDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            Log.d("KAIRO-STT", "A usar reconhecedor ON-DEVICE")
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            Log.d("KAIRO-STT", "A usar reconhecedor PADRAO")
            SpeechRecognizer.createSpeechRecognizer(context)
        }
    }

    private fun ensureRecognizer() {
        if (recognizer == null) {
            useOnDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context) &&
                !fallbackAttempted
            recognizer = createRecognizer(useOnDevice)
            attachListener(recognizer!!, useOnDevice)
        }
    }

    private fun attachListener(r: SpeechRecognizer, currentOnDevice: Boolean) {
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                isListening = false
                val msg = errorMessage(error)
                Log.e("KAIRO-STT", "Erro: $msg (codigo $error)")
                val current = callbacks ?: return

                if (currentOnDevice && !fallbackAttempted &&
                    (error == 12 || error == 13)
                ) {
                    fallbackAttempted = true
                    Log.d("KAIRO-STT", "Fallback para reconhecedor padrao")
                    recognizer?.destroy()
                    recognizer = null
                    useOnDevice = false
                    callbacks = current
                    startWithCurrentCallbacks()
                    return
                }

                if (error == SpeechRecognizer.ERROR_CLIENT ||
                    error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                ) {
                    recognizer?.cancel()
                    recognizer?.destroy()
                    recognizer = null
                }

                callbacks = null
                current.onError.invoke(error, msg)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val current = callbacks ?: return
                callbacks = null
                val candidates = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?: arrayListOf()
                Log.d("KAIRO-STT", "Resultados: $candidates")
                val text = candidates.firstOrNull() ?: ""
                if (text.isNotBlank()) current.onResult.invoke(text)
                else current.onError.invoke(SpeechRecognizer.ERROR_NO_MATCH, "sem resultado")
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val current = callbacks ?: return
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (!partial.isNullOrBlank()) current.onPartial.invoke(partial)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    override fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    override fun startListening(
        onResult: (String) -> Unit,
        onError: (Int, String) -> Unit,
        onPartial: (String) -> Unit
    ) {
        if (isListening) return
        callbacks = Callbacks(onResult, onError, onPartial)
        ensureRecognizer()
        startWithCurrentCallbacks()
    }

    private fun startWithCurrentCallbacks() {
        val current = callbacks ?: return
        isListening = true
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-PT")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pt-PT")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 800L)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        }
        try {
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            isListening = false
            callbacks = null
            current.onError(SpeechRecognizer.ERROR_CLIENT, "nao consegui iniciar o microfone")
        }
    }

    /** Stop and ignore any pending callback from the current recognition. */
    override fun cancel() {
        callbacks = null
        if (isListening) {
            try {
                recognizer?.cancel()
            } catch (_: Exception) {
                // Recognizer already stopped.
            }
            isListening = false
        }
    }

    override fun destroy() {
        cancel()
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
            // Ignore.
        }
        recognizer = null
    }

    private fun errorMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "erro de audio"
        SpeechRecognizer.ERROR_CLIENT -> "erro de cliente"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "sem permissao de microfone"
        SpeechRecognizer.ERROR_NETWORK -> "erro de rede"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "timeout de rede"
        SpeechRecognizer.ERROR_NO_MATCH -> "nao percebi"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "reconhecedor ocupado"
        SpeechRecognizer.ERROR_SERVER -> "erro de servidor"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "sem fala"
        12 -> "idioma nao suportado"
        13 -> "idioma indisponivel"
        else -> "erro desconhecido"
    }
}
