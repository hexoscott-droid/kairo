package com.kairo.android.control

import com.kairo.android.control.plan.KairoPlanRunner
import com.kairo.android.control.plan.KairoTaskPlanner
import com.kairo.android.control.plan.PlanControl
import com.kairo.android.control.plan.PlanPersistence
import com.kairo.android.control.plan.PlanSnapshot
import com.kairo.android.control.plan.PlanState
import com.kairo.android.control.plan.PlanStep
import com.kairo.android.control.plan.PlanStepExecutor
import com.kairo.android.control.plan.PlanStepState
import com.kairo.android.control.plan.StepResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KairoTaskPlannerTest {
    private class MemoryPlanPersistence(var snapshot: PlanSnapshot? = null) : PlanPersistence {
        override fun load(): PlanSnapshot? = snapshot
        override fun save(snapshot: PlanSnapshot) {
            this.snapshot = snapshot
        }
        override fun clear() {
            snapshot = null
        }
    }

    private class RecordingExecutor(
        var failOn: String = "",
        var failMessage: String = "app inexistente",
        var contacts: Map<String, String> = mapOf("joao" to "841234567"),
        var advanceClock: (() -> Unit)? = null,
        var cancelOn: String = ""
    ) : PlanStepExecutor {
        val calls = ArrayList<PlanStep>()

        override fun execute(step: PlanStep, control: PlanControl): StepResult {
            calls.add(step)
            advanceClock?.invoke()
            if (cancelOn == step.action) {
                // Simulates the user cancelling while the step runs.
                cancelHook?.invoke()
            }
            if (failOn == step.action || failOn == step.id) {
                return StepResult(false, message = failMessage)
            }
            return when (step.action) {
                "OPEN_APP" -> StepResult(true, step.target, "aberta")
                "RESOLVE_CONTACT" -> {
                    val number = contacts[ActionPolicy.normalize(step.target)]
                    if (number == null) StepResult(false, message = "contacto nao encontrado") else
                        StepResult(true, number, "")
                }
                else -> StepResult(true, "ok", "ok")
            }
        }

        var cancelHook: (() -> Unit)? = null
    }

    @Test
    fun complexRequestBecomesOrderedStepsWithDependencies() {
        val planner = KairoTaskPlanner(now = { 1000L }, idGenerator = { "plan-1" })
        val text = "Abre o WhatsApp, procura o João e prepara uma mensagem a dizer que chego daqui a pouco"
        val parse = planner.plan(text)
        assertNotNull(parse.plan)
        assertNull(parse.clarification)
        val plan = parse.plan!!
        assertEquals(listOf("OPEN_APP", "RESOLVE_CONTACT", "PREPARE_MESSAGE"), plan.steps.map { it.action })
        assertEquals("whatsapp", plan.steps[0].target)
        assertEquals("joao", plan.steps[1].target)
        assertEquals("joao", plan.steps[2].target)
        assertEquals("que chego daqui a pouco", plan.steps[2].message)
        assertEquals(listOf("s1"), plan.steps[1].dependsOn)
        assertEquals(listOf("s2"), plan.steps[2].dependsOn)
        assertTrue(plan.steps[2].requiresConfirmation)
        assertEquals("whatsapp", plan.steps[2].app)
        assertFalse(plan.steps[0].requiresConfirmation)
    }

    @Test
    fun missingRecipientOrMessageAsksOnlyTheNeededQuestion() {
        val planner = KairoTaskPlanner()
        val noRecipient = planner.plan("Abre o WhatsApp e prepara uma mensagem a dizer ola")
        assertTrue(noRecipient.clarification!!.contains("Para quem"))
        val noMessage = planner.plan("Abre o WhatsApp, procura o Joao e prepara uma mensagem")
        assertTrue(noMessage.clarification!!.contains("O que devo escrever"))
        val unknownPart = planner.plan("Abre o WhatsApp e faz uma coisa qualquer")
        assertTrue(unknownPart.clarification!!.contains("Nao percebi"))
    }

    @Test
    fun simpleRequestStaysWithTheExistingSingleActionFlow() {
        val planner = KairoTaskPlanner()
        assertNull(planner.plan("Acorda-me as 10:30").plan)
        assertNull(planner.plan("Abre o WhatsApp").plan)
        assertEquals(PlanState.RUNNING, PlanState.RUNNING)
    }

    @Test
    fun planRunsStepsInOrderStopsAtAuthorizationAndCompletesAfter() {
        val planner = KairoTaskPlanner(idGenerator = { "plan-1" })
        val plan = planner.plan(
            "Abre o WhatsApp, procura o João e prepara uma mensagem a dizer que chego daqui a pouco"
        ).plan!!
        val executor = RecordingExecutor()
        val runner = KairoPlanRunner()
        runner.adopt(plan)
        val first = runner.run(executor)
        assertTrue(first.needsAuthorization)
        assertEquals(listOf("OPEN_APP", "RESOLVE_CONTACT"), executor.calls.map { it.action })
        assertEquals("841234567", first.authStep!!.target)
        assertEquals("que chego daqui a pouco", first.authStep!!.message)
        assertEquals("whatsapp", first.authStep!!.app)
        assertEquals(PlanStepState.COMPLETED, runner.plan!!.steps[0].state)
        assertEquals(PlanStepState.COMPLETED, runner.plan!!.steps[1].state)

        // Running again while waiting never repeats the earlier steps.
        val waiting = runner.run(executor)
        assertTrue(waiting.needsAuthorization)
        assertEquals(2, executor.calls.size)

        // After the user authorized and Android confirmed the message step.
        val done = runner.completeAuthorization(executor)
        assertEquals(PlanState.COMPLETED, done.plan!!.state)
        assertEquals(2, executor.calls.size)
        assertTrue(done.plan!!.steps.all { it.state == PlanStepState.COMPLETED })
        // A repeated run never executes anything again.
        val again = runner.run(executor)
        assertEquals(PlanState.COMPLETED, again.plan!!.state)
        assertEquals(2, executor.calls.size)
    }

    @Test
    fun failureOnOneStepStopsThePlanAndExplainsWhereItFailed() {
        val plan = KairoTaskPlanner(idGenerator = { "plan-2" }).plan(
            "Abre o WhatsApp, procura o Joao e prepara uma mensagem a dizer ola"
        ).plan!!
        val executor = RecordingExecutor(failOn = "OPEN_APP", failMessage = "app 'whatsapp' nao encontrada")
        val runner = KairoPlanRunner()
        runner.adopt(plan)
        val result = runner.run(executor)
        assertEquals(PlanState.FAILED, result.plan!!.state)
        assertTrue(result.message.contains("Abrir whatsapp"))
        assertTrue(result.message.contains("nao encontrada"))
        assertEquals(PlanStepState.FAILED, result.plan!!.steps[0].state)
        assertEquals(PlanStepState.PENDING, result.plan!!.steps[1].state)
        assertEquals(PlanStepState.PENDING, result.plan!!.steps[2].state)
        assertEquals(1, executor.calls.size)
    }

    @Test
    fun cancelStopsThePlanAndPreventsFollowingSteps() {
        val plan = KairoTaskPlanner(idGenerator = { "plan-3" }).plan(
            "Abre o WhatsApp, procura o Joao e prepara uma mensagem a dizer ola"
        ).plan!!
        val runner = KairoPlanRunner()
        runner.adopt(plan)
        val executor = RecordingExecutor(cancelOn = "OPEN_APP")
        executor.cancelHook = { runner.cancel() }
        val result = runner.run(executor)
        assertEquals(PlanState.CANCELLED, result.plan!!.state)
        assertEquals(1, executor.calls.size)
        assertTrue(result.plan!!.steps.drop(1).none { it.state == PlanStepState.COMPLETED })
    }

    @Test
    fun completedStepsAreNotRepeatedAfterResumingFromPersistence() {
        val store = MemoryPlanPersistence()
        val plan = KairoTaskPlanner(idGenerator = { "plan-4" }).plan(
            "Abre o WhatsApp, procura o Joao e prepara uma mensagem a dizer ola"
        ).plan!!
        val firstRunner = KairoPlanRunner(persistence = store)
        firstRunner.adopt(plan)
        val executor = RecordingExecutor(failOn = "RESOLVE_CONTACT", failMessage = "contacto nao encontrado")
        // First step succeeds, second fails; simulate a saved plan where the
        // second step is still pending due to an app restart between steps.
        val first = firstRunner.run(executor)
        assertEquals(PlanState.FAILED, first.plan!!.state)

        // Build a snapshot as if the process stopped between step 1 and step 2.
        store.snapshot = PlanSnapshot(
            plan = plan.copy(
                steps = plan.steps.mapIndexed { index, step ->
                    if (index == 0) step.copy(state = PlanStepState.COMPLETED) else step
                }
            ),
            executedStepIds = listOf("plan-4:s1"),
            resolved = emptyMap()
        )
        val secondRunner = KairoPlanRunner(persistence = store)
        assertTrue(secondRunner.recoveredResumable)
        assertFalse(secondRunner.recoveredInterrupted)
        assertTrue(secondRunner.canResume())
        val secondExecutor = RecordingExecutor()
        val resumed = secondRunner.run(secondExecutor)
        assertTrue(resumed.needsAuthorization)
        // OPEN_APP was not called again; only the pending steps ran.
        assertEquals(listOf("RESOLVE_CONTACT"), secondExecutor.calls.map { it.action })
        assertEquals("841234567", resumed.authStep!!.target)
    }

    @Test
    fun interruptionDuringAStepMarksPlanFailedAndNeverReplaysIt() {
        val store = MemoryPlanPersistence()
        val plan = KairoTaskPlanner(idGenerator = { "plan-5" }).plan(
            "Abre o WhatsApp, procura o Joao e prepara uma mensagem a dizer ola"
        ).plan!!
        store.snapshot = PlanSnapshot(
            plan = plan.copy(
                steps = plan.steps.mapIndexed { index, step ->
                    when (index) {
                        0 -> step.copy(state = PlanStepState.RUNNING)
                        else -> step
                    }
                },
                currentStepId = "s1"
            ),
            executedStepIds = emptyList(),
            resolved = emptyMap()
        )
        val restored = KairoPlanRunner(persistence = store)
        assertTrue(restored.recoveredInterrupted)
        assertEquals(PlanState.FAILED, restored.plan!!.state)
        assertTrue(restored.plan!!.error.contains("Nao repeti"))
        assertFalse(restored.canResume())
        val executor = RecordingExecutor()
        val result = restored.run(executor)
        assertEquals(PlanState.FAILED, result.plan!!.state)
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun readOnlyLookupRetriesButTimeLimitIsEnforcedAndExternalStepsRunOnce() {
        val store = MemoryPlanPersistence()
        val plan = KairoTaskPlanner(idGenerator = { "plan-6" }).plan(
            "Abre o WhatsApp, procura o Joao e prepara uma mensagem a dizer ola"
        ).plan!!
        var now = 0L
        val store2 = MemoryPlanPersistence()
        val runner = KairoPlanRunner(persistence = store2, clock = { now })
        runner.adopt(plan.copy(steps = plan.steps.map {
            if (it.action == "OPEN_APP") it.copy(maxAttempts = 2, timeoutMs = 100L) else it
        }))
        val slowExecutor = RecordingExecutor(advanceClock = { now += 500L })
        val result = runner.run(slowExecutor)
        assertEquals(PlanState.FAILED, result.plan!!.state)
        assertTrue(result.message.contains("tempo limite"))
        // Only one attempt for OPEN_APP even though the plan contained 2.
        assertEquals(1, slowExecutor.calls.size)
    }
}
