package com.kairo.android.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceControllerTest {
    private class FakeInput : VoiceInput {
        var available = true
        var starts = 0
        var resultCb: ((String) -> Unit)? = null
        var errorCb: ((Int, String) -> Unit)? = null

        override fun isAvailable(): Boolean = available
        override fun startListening(
            onResult: (String) -> Unit,
            onError: (Int, String) -> Unit,
            onPartial: (String) -> Unit
        ) {
            starts++
            resultCb = onResult
            errorCb = onError
        }

        override fun cancel() {
            resultCb = null
        }

        override fun destroy() {}
    }

    private class FakeOutput : VoiceOutput {
        val spoken = ArrayList<String>()
        var done: (() -> Unit)? = null
        var stops = 0

        override fun init(onReady: () -> Unit) {
            onReady()
        }

        override fun speak(text: String, onDone: (() -> Unit)?) {
            spoken.add(text)
            done = onDone
        }

        override fun stop() {
            stops++
        }

        override fun destroy() {}
    }

    private class FakeScheduler : VoiceScheduler {
        private val queue = ArrayDeque<() -> Unit>()
        override fun postDelayed(delayMs: Long, action: () -> Unit) {
            queue.addLast(action)
        }

        override fun post(action: () -> Unit) {
            queue.addLast(action)
        }

        fun runAll() {
            while (queue.isNotEmpty()) {
                queue.removeFirst().invoke()
            }
        }
    }

    private class Harness {
        val input = FakeInput()
        val output = FakeOutput()
        val scheduler = FakeScheduler()
        val states = ArrayList<String>()
        val heard = ArrayList<String>()
        val timing = ArrayList<String>()
        val voice = VoiceController(
            stt = input,
            tts = output,
            scheduler = scheduler,
            onStateChange = { states.add(it) },
            onTranscript = { heard.add(it) },
            onTiming = { stage, _ -> timing.add(stage) }
        )
        var handled: String? = null

        init {
            voice.init()
            voice.startSession { text -> handled = text }
        }
    }

    @Test
    fun continuousSessionListensSpeaksAndListensAgain() {
        val h = Harness()
        assertEquals(1, h.input.starts)
        assertEquals("A ouvir...", h.states.last())

        h.input.resultCb!!.invoke("Acorda-me as 10:30")
        assertEquals("Acorda-me as 10:30", h.handled)
        assertEquals(listOf("Acorda-me as 10:30"), h.heard)
        assertEquals("A pensar...", h.states.last())
        assertTrue(h.timing.contains("stt"))

        h.voice.reply("Quer que eu crie o alarme as 10:30?")
        assertEquals(listOf("Quer que eu crie o alarme as 10:30?"), h.output.spoken)
        assertEquals("A falar...", h.states.last())

        // The utterance finished: KAIRO listens again without a microphone tap.
        h.output.done!!.invoke()
        h.scheduler.runAll()
        assertEquals(2, h.input.starts)
        assertEquals("A ouvir...", h.states.last())
        assertTrue(h.timing.contains("tts"))

        // Second turn in the same session.
        h.input.resultCb!!.invoke("Pode fazer")
        assertEquals("Pode fazer", h.handled)
        h.voice.reply("Alarme criado para as 10:30.")
        h.output.done!!.invoke()
        h.scheduler.runAll()
        assertEquals(3, h.input.starts)
        assertTrue(h.voice.isSessionActive)
    }

    @Test
    fun interruptingSpeechStopsTtsAndListensAgain() {
        val h = Harness()
        h.input.resultCb!!.invoke("Ola")
        h.voice.reply("Uma resposta muito longa que o utilizador quer interromper.")
        val interruptedDone = h.output.done
        val stopsBefore = h.output.stops
        val startsBefore = h.input.starts

        h.voice.interruptSpeaking()
        assertEquals(stopsBefore + 1, h.output.stops)
        assertEquals(startsBefore + 1, h.input.starts)
        assertEquals("A ouvir...", h.states.last())

        // The stale completion of the stopped utterance must not listen again.
        interruptedDone?.invoke()
        h.scheduler.runAll()
        assertEquals(startsBefore + 1, h.input.starts)
    }

    @Test
    fun aSecondReplyReplacesTheFirstOneAndStaleDoneIsIgnored() {
        val h = Harness()
        h.input.resultCb!!.invoke("Ola")
        h.voice.reply("Primeira resposta")
        val firstDone = h.output.done
        val startsAfterFirst = h.input.starts

        h.voice.reply("Segunda resposta")
        assertEquals(listOf("Primeira resposta", "Segunda resposta"), h.output.spoken)

        firstDone?.invoke()
        h.scheduler.runAll()
        assertEquals(startsAfterFirst, h.input.starts)

        h.output.done!!.invoke()
        h.scheduler.runAll()
        assertEquals(startsAfterFirst + 1, h.input.starts)
    }

    @Test
    fun endingSessionStopsSpeechAndMicrophone() {
        val h = Harness()
        h.input.resultCb!!.invoke("Ola")
        h.voice.reply("Resposta")
        val done = h.output.done
        h.voice.endSession("Sessao terminada.")
        assertTrue(!h.voice.isSessionActive)
        assertEquals("Sessao terminada.", h.states.last())

        done?.invoke()
        h.scheduler.runAll()
        assertEquals("Sessao terminada.", h.states.last())
    }

    @Test
    fun silenceErrorsRestartListeningThenEndSession() {
        val h = Harness()
        h.input.errorCb!!.invoke(7, "nao percebi")
        h.scheduler.runAll()
        assertEquals(2, h.input.starts)
        h.input.errorCb!!.invoke(7, "nao percebi")
        h.scheduler.runAll()
        assertEquals(3, h.input.starts)
        h.input.errorCb!!.invoke(7, "nao percebi")
        assertTrue(!h.voice.isSessionActive)
        assertEquals("Sessao terminada por falta de fala.", h.states.last())
    }
}
