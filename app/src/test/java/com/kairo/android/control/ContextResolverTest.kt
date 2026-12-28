package com.kairo.android.control

import com.kairo.android.control.actions.SimInfo
import com.kairo.android.control.context.ContextDecision
import com.kairo.android.control.context.ContextResolver
import com.kairo.android.control.context.DialogueContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextResolverTest {
    private val sim1 = SimInfo(1, 0, "SIM 1", "Vodacom", "icc-1")
    private val sim2 = SimInfo(2, 1, "SIM 2", "Movitel", "icc-2")

    @Test
    fun openThatAppUsesTheLastAppAndAsksWhenMissing() {
        val ctx = DialogueContext()
        val missing = ContextResolver.resolve("Abre aquela aplicação", ctx)
        assertTrue(missing is ContextDecision.Reply)
        assertTrue((missing as ContextDecision.Reply).text.contains("Qual aplicacao"))

        ctx.lastApp = "whatsapp"
        val decision = ContextResolver.resolve("abre aquela aplicação", ctx)
        assertEquals(ContextDecision.OpenLastApp("whatsapp"), decision)

        // An incomplete "abre" asks only for the missing application.
        assertTrue(ContextResolver.resolve("abre", ctx) is ContextDecision.Reply)
    }

    @Test
    fun callHimAndMessageHimUseTheLastRecipient() {
        val ctx = DialogueContext()
        assertTrue(ContextResolver.resolve("liga-lhe", ctx) is ContextDecision.Reply)
        ctx.lastRecipient = "Joao"
        ctx.lastRecipientNumber = "841234567"
        assertEquals(ContextDecision.CallLast("Joao"), ContextResolver.resolve("liga-lhe", ctx))

        ctx.lastMessage = "chego ja"
        assertEquals(
            ContextDecision.MessageLast("Joao", "chego ja"),
            ContextResolver.resolve("manda-lhe", ctx)
        )
        assertEquals(
            ContextDecision.MessageLast("Joao", "estou a chegar"),
            ContextResolver.resolve("diz-lhe que estou a chegar", ctx)
        )
    }

    @Test
    fun otherSimChoosesTheAlternativeAvailableCard() {
        val ctx = DialogueContext(lastSimSubscriptionId = 1)
        val decision = ContextResolver.resolve(
            "usa o outro SIM", ctx, listOf(sim2, sim1), preferredSimId = null
        )
        assertTrue(decision is ContextDecision.UseSim)
        val sim = decision as ContextDecision.UseSim
        assertEquals(2, sim.sim.subscriptionId)
        assertEquals("SIM 2 (Movitel)", sim.label)

        // Only one SIM: say so instead of pretending another exists.
        val one = ContextResolver.resolve("usa o outro sim", ctx, listOf(sim1))
        assertTrue(one is ContextDecision.Reply)
        assertTrue((one as ContextDecision.Reply).text.contains("So ha um SIM"))

        val noSim = ContextResolver.resolve("usa o outro sim", ctx, emptyList())
        assertTrue(noSim is ContextDecision.Reply)

        val explicit = ContextResolver.resolve("usa o sim 2", ctx, listOf(sim1, sim2))
        assertEquals(2, (explicit as ContextDecision.UseSim).sim.subscriptionId)
    }

    @Test
    fun resumeAndCancelReferToTheLastTask() {
        val ctx = DialogueContext(lastPlanId = "plan-1")
        assertEquals(ContextDecision.ResumeTask("plan-1"), ContextResolver.resolve("continua a tarefa", ctx))
        assertEquals(ContextDecision.CancelTask("plan-1"), ContextResolver.resolve("cancela a tarefa", ctx))

        val none = ContextResolver.resolve("cancela a tarefa", DialogueContext())
        assertTrue(none is ContextDecision.Reply)
        // Plain "continua" stays with the voice layer when there is no task.
        assertEquals(ContextDecision.None, ContextResolver.resolve("continua", ctx))
    }

    @Test
    fun normalCommandIsNotHijackedByContext() {
        val ctx = DialogueContext(lastApp = "youtube", lastRecipient = "Maria")
        assertEquals(ContextDecision.None, ContextResolver.resolve("abre o WhatsApp", ctx))
        assertEquals(ContextDecision.None, ContextResolver.resolve("que horas sao", ctx))
    }
}
