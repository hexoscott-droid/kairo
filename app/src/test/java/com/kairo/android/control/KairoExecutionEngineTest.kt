package com.kairo.android.control

import com.kairo.android.api.IntentResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KairoExecutionEngineTest {
    private class FakeExecutor(
        var result: Result<String> = Result.success("Feito."),
        var throwError: Exception? = null
    ) : ActionExecutor {
        val calls = ArrayList<StructuredIntent>()

        override fun execute(
            action: String,
            target: String,
            message: String,
            repeat: Boolean,
            simSubscriptionId: Int?,
            simLabel: String
        ): Result<String> {
            calls.add(
                StructuredIntent(
                    action, target, message, repeat,
                    simSubscriptionId, simLabel, false, "test"
                )
            )
            throwError?.let { throw it }
            return result
        }
    }

    private fun engine(executor: FakeExecutor) =
        KairoExecutionEngine(executor, idGenerator = { "op-1" })

    @Test
    fun validIntentRunsOnceAndReportsVerifiedSuccess() {
        val executor = FakeExecutor(Result.success("Alarme agendado para as 10:30."))
        val engine = engine(executor)
        val intent = StructuredIntent("SET_ALARM", "10:30")
        val first = engine.execute(intent, "op-1")
        assertTrue(first.success)
        assertTrue(first.verified)
        assertEquals("Alarme agendado para as 10:30.", first.message)
        assertEquals(1, executor.calls.size)

        // Same action id again: never executes a second time.
        val second = engine.execute(intent, "op-1")
        assertFalse(second.success)
        assertFalse(second.verified)
        assertEquals("DUPLICATE", second.errorCode)
        assertEquals(1, executor.calls.size)
    }

    @Test
    fun invalidActionIsRejectedBeforeExecution() {
        val executor = FakeExecutor()
        val engine = engine(executor)
        val result = engine.execute(StructuredIntent("RUN_SHELL", "rm -rf /"), "op-shell")
        assertFalse(result.success)
        assertEquals("INVALID_INTENT", result.errorCode)
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun invalidAlarmTimeAndEmptyRecipientAreRejected() {
        val executor = FakeExecutor()
        val engine = engine(executor)
        assertEquals("INVALID_INTENT", engine.execute(StructuredIntent("SET_ALARM", "25:99")).errorCode)
        assertEquals("INVALID_INTENT", engine.execute(StructuredIntent("CALL", "  ")).errorCode)
        assertEquals(
            "INVALID_INTENT",
            engine.execute(StructuredIntent("PREPARE_MESSAGE", "Joao", " ")).errorCode
        )
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun realExecutorFailureIsReportedAsFailureNotSuccess() {
        val executor = FakeExecutor(Result.failure(Exception("app 'inexistente' nao encontrada")))
        val engine = engine(executor)
        val result = engine.execute(StructuredIntent("OPEN_APP", "inexistente"), "op-app")
        assertFalse(result.success)
        assertFalse(result.verified)
        assertEquals("EXECUTION_FAILED", result.errorCode)
        assertTrue(result.message.contains("nao encontrada"))
    }

    @Test
    fun missingContactFailureIsReportedTruthfully() {
        val executor = FakeExecutor(Result.failure(Exception("nao encontrei o contacto 'Ninguem'")))
        val engine = engine(executor)
        val result = engine.execute(StructuredIntent("CALL", "Ninguem"), "op-contact")
        assertFalse(result.success)
        assertFalse(result.verified)
        assertTrue(result.message.contains("contacto"))
    }

    @Test
    fun unexpectedExecutorExceptionBecomesFailure() {
        val executor = FakeExecutor(throwError = IllegalStateException("falha inesperada"))
        val engine = engine(executor)
        val result = engine.execute(StructuredIntent("OPEN_APP", "whatsapp"), "op-ex")
        assertFalse(result.success)
        assertEquals("EXCEPTION", result.errorCode)
        assertFalse(result.verified)
    }

    @Test
    fun simSelectionIsPassedToTheExecutorOnlyWhenConfirmed() {
        val executor = FakeExecutor(Result.success("Chamada iniciada."))
        val engine = engine(executor)
        val intent = StructuredIntent(
            action = "CALL",
            target = "841234567",
            simSubscriptionId = 2,
            simLabel = "SIM 2 (Vodacom)"
        )
        assertNull(engine.validate(intent))
        val result = engine.execute(intent, "op-call")
        assertTrue(result.success)
        assertEquals(2, executor.calls.single().simSubscriptionId)
        assertEquals("SIM 2 (Vodacom)", executor.calls.single().simLabel)
    }

    @Test
    fun invalidTimerAndVolumeAreRejected() {
        val engine = engine(FakeExecutor())
        assertEquals("INVALID_INTENT", engine.execute(StructuredIntent("SET_TIMER", "0")).errorCode)
        assertEquals("INVALID_INTENT", engine.execute(StructuredIntent("SET_VOLUME", "200")).errorCode)
        assertNull(engine.validate(StructuredIntent("SET_TIMER", "300")))
        assertNull(engine.validate(StructuredIntent("SET_VOLUME", "silenciar")))
        assertNull(engine.validate(StructuredIntent("OPEN_SETTINGS", "wifi")))
    }

    @Test
    fun aiIntentMapperConvertsOnlySupportedOperations() {
        fun ai(
            name: String,
            application: String = "",
            target: String = "",
            recipient: String = "",
            message: String = "",
            query: String = "",
            requires: Boolean = false
        ) = IntentResult(name, application, target, recipient, message, query, requires, 0.9, "m")

        val open = AiIntentMapper.map(ai("OPEN_APP", application = "WhatsApp"))
        assertNotNull(open)
        assertEquals("OPEN_APP", open!!.action)
        assertEquals("WhatsApp", open.target)
        assertFalse(open.requiresConfirmation)

        val send = AiIntentMapper.map(
            ai("SEND_MESSAGE", recipient = "Joao", message = "Ola", requires = false)
        )
        assertNotNull(send)
        assertEquals("PREPARE_MESSAGE", send!!.action)
        assertEquals("Joao", send.target)
        assertEquals("Ola", send.message)
        assertTrue(send.requiresConfirmation)

        val call = AiIntentMapper.map(ai("CALL", recipient = "Maria"))
        assertEquals("CALL", call!!.action)
        assertTrue(call.requiresConfirmation)

        // Unsupported AI intents are not guessed into a different operation.
        assertNull(AiIntentMapper.map(ai("UNKNOWN")))
        assertNull(AiIntentMapper.map(ai("CLOSE_APP", application = "WhatsApp")))
        assertNull(AiIntentMapper.map(ai("SEARCH", query = "noticias")))
        assertNull(AiIntentMapper.map(ai("SET_BRIGHTNESS", query = "50")))
    }
}
