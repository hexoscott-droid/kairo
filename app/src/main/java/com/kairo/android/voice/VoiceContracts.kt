package com.kairo.android.voice

import android.os.Handler
import android.os.Looper

/** Speech recognition port, implemented by SpeechRecognizerManager. */
interface VoiceInput {
    fun isAvailable(): Boolean
    fun startListening(
        onResult: (String) -> Unit,
        onError: (Int, String) -> Unit,
        onPartial: (String) -> Unit = {}
    )
    fun cancel()
    fun destroy()

    /**
     * Optional second recognizer used while KAIRO is speaking. The default
     * no-op keeps simple fakes and devices without barge-in working.
     */
    fun startBargeIn(onSpeech: (String) -> Unit) {}
    fun stopBargeIn() {}
}

/** Speech output port, implemented by TextToSpeechManager. */
interface VoiceOutput {
    fun init(onReady: () -> Unit)
    fun speak(text: String, onDone: (() -> Unit)?)
    fun stop()
    fun destroy()
    fun setRate(rate: Float) {}
}

/** Small scheduler port so the continuous session can be tested on the JVM. */
interface VoiceScheduler {
    fun postDelayed(delayMs: Long, action: () -> Unit)
    fun post(action: () -> Unit)
}

class MainThreadScheduler : VoiceScheduler {
    private val main = Handler(Looper.getMainLooper())
    override fun postDelayed(delayMs: Long, action: () -> Unit) {
        main.postDelayed(action, delayMs)
    }
    override fun post(action: () -> Unit) {
        main.post(action)
    }
}
