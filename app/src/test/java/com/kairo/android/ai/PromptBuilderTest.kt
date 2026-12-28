package com.kairo.android.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBuilderTest {
    @Test
    fun screenContextIsNotSentWithoutAnExplicitRequest() {
        val text = PromptBuilder.buildUserText("O que me contas?", null)
        assertFalse(text.contains(PromptBuilder.SCREEN_CONTEXT_PROMPT))
        assertTrue(text.contains("O que me contas?"))
    }

    @Test
    fun screenContextIsAddedOnlyWhenProvided() {
        val text = PromptBuilder.buildUserText(
            "O que esta no ecra?",
            "Aplicacao aberta: WhatsApp"
        )
        assertTrue(text.contains(PromptBuilder.SCREEN_CONTEXT_PROMPT))
        assertTrue(text.contains("Aplicacao aberta: WhatsApp"))
    }

    @Test
    fun newTopicAfterAnActionDoesNotReuseScreenContext() {
        val text = PromptBuilder.buildUserText(
            "O que me contas?",
            "Aplicacao aberta: Relogio",
            newTopic = true
        )
        assertTrue(text.contains(PromptBuilder.NEW_TOPIC_PROMPT))
        assertFalse(text.contains(PromptBuilder.SCREEN_CONTEXT_PROMPT))
        assertFalse(text.contains("Relogio"))
    }
}
