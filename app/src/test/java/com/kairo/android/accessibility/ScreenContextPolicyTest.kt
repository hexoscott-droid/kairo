package com.kairo.android.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenContextPolicyTest {
    @Test
    fun screenContextIsNotAttachedToGeneralQuestionsOrCommands() {
        assertFalse(ScreenContextProvider.shouldAttachContext("O que me contas?"))
        assertFalse(ScreenContextProvider.shouldAttachContext("Quanto tempo falta?"))
        assertFalse(ScreenContextProvider.shouldAttachContext("Abre o WhatsApp"))
        assertFalse(ScreenContextProvider.shouldAttachContext("Acorda-me às 10:30"))
        assertFalse(ScreenContextProvider.shouldAttachContext("Conta-me uma historia"))
    }

    @Test
    fun screenContextIsAttachedOnlyWhenTheUserAsksAboutTheScreen() {
        assertTrue(ScreenContextProvider.shouldAttachContext("O que esta no ecra?"))
        assertTrue(ScreenContextProvider.shouldAttachContext("Le-me o ecrã"))
        assertTrue(ScreenContextProvider.shouldAttachContext("Onde estou?"))
        assertTrue(ScreenContextProvider.shouldAttachContext("O que diz aqui?"))
    }
}
