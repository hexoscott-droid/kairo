package com.kairo.android.control

import org.junit.Assert.assertEquals
import org.junit.Test

class ConfirmationPhrasesTest {
    private fun assertConfirmation(text: String, expected: Confirmation) {
        assertEquals(text, expected, ActionPolicy.classifyConfirmation(text))
    }

    @Test
    fun naturalAffirmativeAnswersAreAccepted() {
        assertConfirmation("Sim", Confirmation.YES)
        assertConfirmation("sim.", Confirmation.YES)
        assertConfirmation("SIM!", Confirmation.YES)
        assertConfirmation("Pode fazer", Confirmation.YES)
        assertConfirmation("Pode fazer.", Confirmation.YES)
        assertConfirmation("Está bem", Confirmation.YES)
        assertConfirmation("esta bem", Confirmation.YES)
        assertConfirmation("Confirmo", Confirmation.YES)
        assertConfirmation("Confirmo.", Confirmation.YES)
        assertConfirmation("Claro", Confirmation.YES)
        assertConfirmation("Faz isso", Confirmation.YES)
        assertConfirmation("OK", Confirmation.YES)
    }

    @Test
    fun naturalRefusalsAreAccepted() {
        assertConfirmation("Não", Confirmation.NO)
        assertConfirmation("não.", Confirmation.NO)
        assertConfirmation("Cancela", Confirmation.NO)
        assertConfirmation("Deixa estar", Confirmation.NO)
        assertConfirmation("Deixa estar.", Confirmation.NO)
        assertConfirmation("Não quero", Confirmation.NO)
        assertConfirmation("Não quero.", Confirmation.NO)
    }

    @Test
    fun otherSentencesAreNotConfirmations() {
        assertConfirmation("Acorda-me às 10:30", Confirmation.NONE)
        assertConfirmation("O que me contas?", Confirmation.NONE)
        assertConfirmation("Não quero alarme para as 10:30", Confirmation.NONE)
        assertConfirmation("", Confirmation.NONE)
    }
}
