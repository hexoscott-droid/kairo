package com.kairo.android.control

import com.kairo.android.control.actions.SimInfo
import com.kairo.android.control.actions.SimPolicy
import com.kairo.android.control.actions.SimSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimPolicyTest {
    private val sim1 = SimInfo(1, 0, "SIM 1", "Vodacom", "icc-1")
    private val sim2 = SimInfo(2, 1, "SIM 2", "Movitel", "icc-2")

    @Test
    fun twoSimsWithoutPreferenceAskTheUser() {
        val result = SimPolicy.choose(listOf(sim2, sim1), null)
        assertTrue(result is SimSelection.NeedsChoice)
        val choice = result as SimSelection.NeedsChoice
        assertEquals(listOf(1, 2), choice.sims.map { it.subscriptionId })
    }

    @Test
    fun oneSimIsSelectedAutomatically() {
        val result = SimPolicy.choose(listOf(sim1), null)
        assertTrue(result is SimSelection.Selected)
        assertEquals(1, (result as SimSelection.Selected).sim.subscriptionId)
    }

    @Test
    fun preferredSimIsSelectedWhenActive() {
        val result = SimPolicy.choose(listOf(sim1, sim2), 2)
        assertTrue(result is SimSelection.Selected)
        assertEquals("Movitel", (result as SimSelection.Selected).sim.carrierName)
    }

    @Test
    fun missingPreferredSimFallsBackToRealChoices() {
        assertEquals(
            SimSelection.NeedsChoice(listOf(sim1, sim2)),
            SimPolicy.choose(listOf(sim1, sim2), 99)
        )
        assertEquals(
            SimSelection.Selected(sim1),
            SimPolicy.choose(listOf(sim1), 99)
        )
    }

    @Test
    fun androidDefaultSimIsExplicit() {
        assertEquals(SimSelection.Default, SimPolicy.choose(listOf(sim1, sim2), SimPolicy.DEFAULT_SIM))
    }

    @Test
    fun noSimIsReportedTruthfully() {
        val result = SimPolicy.choose(emptyList(), null)
        assertTrue(result is SimSelection.NoSim)
        assertTrue((result as SimSelection.NoSim).message.contains("Nenhum SIM".replace("N", "n")))
    }

    @Test
    fun naturalChoiceParsingUsesTheRealSimList() {
        val sims = listOf(sim2, sim1)
        assertEquals(1, SimPolicy.parseChoice("1", sims)?.subscriptionId)
        assertEquals(1, SimPolicy.parseChoice("SIM 1", sims)?.subscriptionId)
        assertEquals(1, SimPolicy.parseChoice("primeiro", sims)?.subscriptionId)
        assertEquals(2, SimPolicy.parseChoice("sim 2.", sims)?.subscriptionId)
        assertEquals(2, SimPolicy.parseChoice("segundo", sims)?.subscriptionId)
        assertNull(SimPolicy.parseChoice("3", sims))
        assertNull(SimPolicy.parseChoice("xyz", sims))
    }

    @Test
    fun labelsUseSlotOrderAndCarrier() {
        assertEquals("SIM 1 (Vodacom)", SimPolicy.label(sim1, listOf(sim2, sim1)))
        assertEquals("SIM 2 (Movitel)", SimPolicy.label(sim2, listOf(sim2, sim1)))
        val question = SimPolicy.question(listOf(sim2, sim1))
        assertTrue(question.contains("1: SIM 1 (Vodacom)"))
        assertTrue(question.contains("2: SIM 2 (Movitel)"))
    }
}
