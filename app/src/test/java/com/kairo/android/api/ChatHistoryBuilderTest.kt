package com.kairo.android.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatHistoryBuilderTest {
    private fun history(count: Int): List<ChatMessage> =
        (0 until count).map { index ->
            val role = if (index % 2 == 0) "user" else "assistant"
            ChatMessage(role, "msg-$index")
        }

    @Test
    fun emptyHistorySendsOnlyCurrentUserMessage() {
        val result = ChatHistoryBuilder.build(emptyList(), "Ola KAIRO")
        assertEquals(1, result.size)
        assertEquals("user", result[0].role)
        assertEquals("Ola KAIRO", result[0].content)
    }

    @Test
    fun oneHistoryMessageIsKeptWithCurrentMessage() {
        val result = ChatHistoryBuilder.build(
            listOf(ChatMessage("user", "Ola")),
            "Tudo bem?"
        )
        assertEquals(2, result.size)
        assertEquals("Ola", result[0].content)
        assertEquals("user", result[0].role)
        assertEquals("Tudo bem?", result[1].content)
        assertEquals("user", result[1].role)
    }

    @Test
    fun twelveMessagesAreSentWithoutSummary() {
        val result = ChatHistoryBuilder.build(history(11), "actual")
        assertEquals(12, result.size)
        assertEquals("user", result.last().role)
        assertEquals("actual", result.last().content)
        assertFalse(result.last().content.contains("Resumo"))
    }

    @Test
    fun historyOfTwelvePlusCurrentIsReducedToTwelve() {
        val result = ChatHistoryBuilder.build(history(12), "actual")
        assertEquals(12, result.size)
        assertEquals("user", result.last().role)
        assertTrue(result.last().content.endsWith("actual"))
        assertTrue(result.last().content.contains("Resumo do contexto anterior"))
    }

    @Test
    fun moreThanTwelveMessagesKeepsRecentContextAndSummarisesOld() {
        val result = ChatHistoryBuilder.build(history(30), "actual")
        assertEquals(12, result.size)
        assertEquals("user", result.last().role)
        assertTrue(result.last().content.endsWith("actual"))
        assertTrue(result.last().content.contains("Resumo do contexto anterior"))
        // The most recent previous turn (msg-29, assistant) is still present.
        assertTrue(result.any { it.content == "msg-29" })
        // The current user message is never dropped.
        assertTrue(result.last().content.contains("actual"))
    }

    @Test
    fun sanitizeRejectsEmptyList() {
        val error = try {
            ChatHistoryBuilder.sanitize(emptyList())
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertNotNull(error)
    }

    @Test
    fun sanitizeRejectsBlankMessages() {
        val error = try {
            ChatHistoryBuilder.sanitize(listOf(ChatMessage("user", "   ")))
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertNotNull(error)
    }

    @Test
    fun sanitizeTruncatesToTwelveAndKeepsLastUserMessage() {
        val messages = (0 until 15).map { index ->
            val role = if (index == 14) "user" else if (index % 2 == 0) "user" else "assistant"
            ChatMessage(role, "m$index")
        }
        val result = ChatHistoryBuilder.sanitize(messages)
        assertEquals(12, result.size)
        assertEquals("user", result.last().role)
        assertEquals("m14", result.last().content)
    }

    @Test
    fun sanitizeDropsTrailingAssistantMessages() {
        val result = ChatHistoryBuilder.sanitize(
            listOf(
                ChatMessage("user", "ola"),
                ChatMessage("assistant", "ola, senhor"),
                ChatMessage("assistant", "mais uma")
            )
        )
        assertEquals(1, result.size)
        assertEquals("user", result.last().role)
        assertEquals("ola", result.last().content)
    }

    @Test
    fun sanitizeRejectsListWithNoUserMessage() {
        val error = try {
            ChatHistoryBuilder.sanitize(
                listOf(ChatMessage("assistant", "ola"), ChatMessage("system", "x"))
            )
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertNotNull(error)
    }

    @Test
    fun onlyAllowedRolesAreKept() {
        val result = ChatHistoryBuilder.sanitize(
            listOf(
                ChatMessage("system", "ignorar"),
                ChatMessage("user", "ola"),
                ChatMessage("assistant", "ola, senhor"),
                ChatMessage("tool", "ignorar"),
                ChatMessage("user", "tudo bem?")
            )
        )
        assertEquals(3, result.size)
        assertTrue(result.all { it.role == "user" || it.role == "assistant" })
    }
}
