package com.kairo.android.voice.stt

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

class SpeechRecognizerManager(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null
    private var isListening = false
    private var useOnDevice = false
    private var fallbackAttempted = false
    private var onResult: ((String) -> Unit)? = null
    private var onError: ((String) -> Unit)? = null
    private var onPartial: ((String) -> Unit)? = null

    private fun createRecognizer(onDevice: Boolean): SpeechRecognizer {
        return if (onDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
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

                if (currentOnDevice && !fallbackAttempted &&
                    (error == 12 || error == 13)) {
                    fallbackAttempted = true
                    Log.d("KAIRO-STT", "Fallback para reconhecedor padrao")
                    destroy()
                    startListening(onResult!!, onError!!, onPartial!!)
                    return
                }

                onError?.invoke("$msg (codigo $error)")
            }
            override fun onResults(results: Bundle?) {
                isListening = false
                val candidates = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?: arrayListOf()
                Log.d("KAIRO-STT", "Resultados: $candidates")
                val text = candidates.firstOrNull() ?: ""
                if (text.isNotBlank()) onResult?.invoke(text)
                else onError?.invoke("sem resultado")
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (!partial.isNullOrBlank()) onPartial?.invoke(partial)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
        onPartial: (String) -> Unit = {}
    ) {
        if (isListening) return
        ensureRecognizer()
        this.onResult = onResult
        this.onError = onError
        this.onPartial = onPartial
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
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        }
        recognizer?.startListening(intent)
    }

    fun stopListening() {
        if (isListening) {
            recognizer?.stopListening()
            isListening = false
        }
    }

    fun destroy() {
        recognizer?.destroy()
        recognizer = null
        isListening = false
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
