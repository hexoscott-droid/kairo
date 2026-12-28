package com.kairo.android.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceBargeInTest {
    private class FakeInput : VoiceInput {
        var starts = 0
        var bargeStarts = 0
        var bargeStops = 0
        var resultCb: ((String) -> Unit)? = null
        var bargeCb: ((String) -> Unit)? = null

        override fun isAvailable(): Boolean = true
        override fun startListening(
            onResult: (String) -> Unit,
            onError: (Int, String) -> Unit,
            onPartial: (String) -> Unit
        ) {
            starts++
            resultCb = onResult
        }

        override fun cancel() {
            resultCb = null
        }

        override fun destroy() {}
        override fun startBargeIn(onSpeech: (String) -> Unit) {
            bargeStarts++
            bargeCb = onSpeech
        }

        override fun stopBargeIn() {
            bargeStops++
            bargeCb = null
        }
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
            while (queue.isNotEmpty()) queue.removeFirst().invoke()
        }
    }

    private class Harness {
        val input = FakeInput()
        val output = FakeOutput()
        val scheduler = FakeScheduler()
        val states = ArrayList<String>()
        val heard = ArrayList<String>()
        var handled: String? = null
        val voice = VoiceController(
            stt = input,
            tts = output,
            scheduler = scheduler,
            onStateChange = { states.add(it) },
            onTranscript = { heard.add(it) }
        )

        init {
            voice.init()
            voice.startSession { text -> handled = text }
        }
    }

    @Test
    fun userSpeechDuringReplyStopsTtsAndBecomesNextTurn() {
        val h = Harness()
        h.input.resultCb!!.invoke("Ola")
        h.voice.reply("Esta e uma resposta muito longa do KAIRO.")
        assertEquals(1, h.input.bargeStarts)
        val stopsBefore = h.output.stops
        val startsBefore = h.input.starts

        h.input.bargeCb!!.invoke("sim")
        assertEquals(stopsBefore + 1, h.output.stops)
        assertEquals("sim", h.handled)
        assertEquals("sim", h.heard.last())
        assertTrue(h.states.last().startsWith("A pensar"))

        // The stale done callback of the interrupted utterance is ignored.
        h.output.done?.invoke()
        h.scheduler.runAll()
        assertEquals(startsBefore, h.input.starts)
    }

    @Test
    fun kairoOwnVoiceIsIgnoredAsEcho() {
        val h = Harness()
        h.input.resultCb!!.invoke("Ola")
        h.voice.reply("Quer que eu crie o alarme as 10:30?")
        val stopsBefore = h.output.stops

        h.input.bargeCb!!.invoke("alarme as 10:30")
        assertEquals(stopsBefore, h.output.stops)
        assertEquals("Ola", h.handled)
        assertEquals("A falar...", h.states.last())

        // Real user words are still accepted after the echo.
        h.input.bargeCb!!.invoke("sim")
        assertEquals(stopsBefore + 1, h.output.stops)
        assertEquals("sim", h.handled)
    }

    @Test
    fun echoDetectionAcceptsShortAnswersAndRejectsOwnSentence() {
        assertTrue(VoiceController.looksLikeEcho("o alarme as 10 30", "Quer que eu crie o alarme as 10:30?"))
        assertTrue(VoiceController.looksLikeEcho("", "qualquer coisa"))
        assertFalse(VoiceController.looksLikeEcho("sim", "Quer que eu crie o alarme as 10:30?"))
        assertFalse(VoiceController.looksLikeEcho("para", "Uma resposta comprida"))
        assertFalse(VoiceController.looksLikeEcho("nao quero", "Quer que eu crie o alarme?"))
    }

    @Test
    fun progressSpeechDoesNotListenAndIsReplacedByFinalReply() {
        val h = Harness()
        h.input.resultCb!!.invoke("O que me contas?")
        val startsBefore = h.input.starts
        h.voice.speakProgress("Ainda estou a consultar. Um momento.")
        assertEquals(startsBefore, h.input.starts)
        assertEquals("Ainda estou a consultar. Um momento.", h.output.spoken.last())
        val progressDone = h.output.done

        h.voice.reply("Resposta final.")
        assertEquals("Resposta final.", h.output.spoken.last())
        progressDone?.invoke()
        h.scheduler.runAll()
        // Stale progress completion must not start listening during the final reply.
        assertEquals(startsBefore, h.input.starts)

        h.output.done!!.invoke()
        h.scheduler.runAll()
        assertEquals(startsBefore + 1, h.input.starts)
    }

    @Test
    fun continueSpeakingRepeatsLastReplyInActiveSession() {
        val h = Harness()
        h.input.resultCb!!.invoke("Ola")
        h.voice.reply("Uma resposta para continuar.")
        h.output.done!!.invoke()
        h.scheduler.runAll()
        val startsBefore = h.input.starts
        h.voice.interruptSpeaking()
        assertEquals(startsBefore + 1, h.input.starts)

        h.voice.continueSpeaking()
        assertEquals(2, h.output.spoken.count { it == "Uma resposta para continuar." })
        assertEquals("A falar...", h.states.last())
    }
}
