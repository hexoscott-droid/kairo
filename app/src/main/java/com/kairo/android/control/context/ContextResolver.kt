package com.kairo.android.control.context

import com.kairo.android.control.ActionPolicy
import com.kairo.android.control.actions.SimInfo
import com.kairo.android.control.actions.SimPolicy

/** Result of resolving a follow-up command against the conversation context. */
sealed class ContextDecision {
    object None : ContextDecision()
    data class Reply(val text: String) : ContextDecision()
    data class OpenLastApp(val target: String) : ContextDecision()
    data class CallLast(val target: String) : ContextDecision()
    data class MessageLast(val target: String, val message: String) : ContextDecision()
    data class UseSim(val sim: SimInfo, val label: String) : ContextDecision()
    data class ResumeTask(val planId: String) : ContextDecision()
    data class CancelTask(val planId: String) : ContextDecision()
}

/**
 * Pure resolver for incomplete phrases and references to previous turns.
 * It never invents a target: without context it asks only the missing piece.
 */
object ContextResolver {
    private val OPEN_LAST = setOf(
        "abre aquela aplicacao", "abre aquela app", "abre aquele app",
        "abre aquela aplicacao outra vez", "abre a mesma aplicacao",
        "abre o mesmo", "abre aquilo", "abre aquela",
        "volta a abrir aquela aplicacao"
    )
    private val OPEN_BARE = setOf(
        "abre", "abrir", "abri", "abre aplicacao", "abre uma aplicacao",
        "abre a aplicacao"
    )
    private val CALL_LAST = setOf(
        "liga lhe", "liga-lhe", "liga para ele", "liga para ela",
        "chama outra vez", "liga outra vez", "volta a ligar", "liga de novo",
        "telefona lhe", "telefona-lhe"
    )
    private val CALL_BARE = setOf(
        "liga", "ligar", "chama", "chamar", "telefona", "telefonar",
        "faz uma chamada", "faz chamada"
    )
    private val MESSAGE_LAST = setOf(
        "manda lhe", "manda-lhe", "envia lhe", "envia-lhe",
        "manda outra vez", "envia outra vez", "manda a mesma mensagem",
        "envia a mesma mensagem", "diz lhe", "diz-lhe",
        "manda mensagem", "envia mensagem", "prepara mensagem",
        "manda uma mensagem", "envia uma mensagem"
    )
    private val OTHER_SIM = setOf(
        "usa o outro sim", "usa o outro cartao", "muda para o outro sim",
        "usa outro sim", "usa o outro numero", "escolhe o outro sim",
        "usa o outro", "outro sim"
    )
    private val RESUME = setOf(
        "continua a tarefa", "continua com a tarefa", "retoma a tarefa",
        "retoma o plano", "continua o plano", "continua isso",
        "continua com isso", "retoma", "retomar"
    )
    private val CANCEL_TASK = setOf(
        "cancela a tarefa", "cancela a rotina", "cancela o plano",
        "cancela a tarefa toda", "para a tarefa", "abandona a tarefa"
    )

    fun resolve(
        text: String,
        context: DialogueContext,
        availableSims: List<SimInfo> = emptyList(),
        preferredSimId: Int? = null
    ): ContextDecision {
        val norm = ActionPolicy.normalize(text)
        if (norm.isEmpty()) return ContextDecision.None

        if (norm in RESUME) {
            return if (context.lastPlanId.isNotBlank()) {
                ContextDecision.ResumeTask(context.lastPlanId)
            } else {
                ContextDecision.None
            }
        }
        if (norm in CANCEL_TASK) {
            return if (context.lastPlanId.isNotBlank()) {
                ContextDecision.CancelTask(context.lastPlanId)
            } else {
                ContextDecision.Reply("Nao ha nenhuma tarefa em curso para cancelar.")
            }
        }
        if (norm in OPEN_LAST || (norm.startsWith("abre ") && norm.contains("aquela aplica"))) {
            return if (context.lastApp.isBlank()) {
                ContextDecision.Reply("Qual aplicacao quer abrir?")
            } else {
                ContextDecision.OpenLastApp(context.lastApp)
            }
        }
        if (norm in OPEN_BARE) {
            return ContextDecision.Reply("Qual aplicacao quer abrir?")
        }
        if (norm in CALL_LAST || norm.contains("liga lhe") || norm.contains("liga-lhe")) {
            return lastCall(context)
        }
        if (norm in CALL_BARE) {
            return ContextDecision.Reply("Para quem quer ligar?")
        }
        if (norm in MESSAGE_LAST || norm.startsWith("manda lhe ") || norm.startsWith("diz lhe ") ||
            norm.startsWith("envia lhe ")
        ) {
            val message = messageTail(norm)
            if (context.lastRecipient.isBlank() && context.lastRecipientNumber.isBlank()) {
                return ContextDecision.Reply("Para quem quer enviar a mensagem?")
            }
            val target = context.lastRecipient.ifBlank { context.lastRecipientNumber }
            if (message.isEmpty() && context.lastMessage.isBlank()) {
                return ContextDecision.Reply("O que devo escrever na mensagem para $target?")
            }
            return ContextDecision.MessageLast(target, message.ifEmpty { context.lastMessage })
        }
        if (norm in OTHER_SIM) {
            return otherSim(context, availableSims, preferredSimId)
        }
        val simChoice = simIndexChoice(norm, availableSims)
        if (simChoice != null) return simChoice
        return ContextDecision.None
    }

    private fun lastCall(context: DialogueContext): ContextDecision {
        val target = context.lastRecipient.ifBlank { context.lastRecipientNumber }
        return if (target.isBlank()) {
            ContextDecision.Reply("Para quem quer ligar?")
        } else {
            ContextDecision.CallLast(target)
        }
    }

    private fun messageTail(norm: String): String {
        for (prefix in listOf("diz lhe que ", "manda lhe que ", "envia lhe que ", "diz que ")) {
            if (norm.startsWith(prefix)) return norm.removePrefix(prefix).trim()
        }
        val markers = listOf(" diz que ", " manda lhe que ", " manda lhe ", " envia lhe que ",
            " envia lhe ", " diz lhe que ", " diz lhe ", " manda ", " envia ")
        for (marker in markers) {
            val idx = norm.indexOf(marker)
            if (idx >= 0) {
                val tail = norm.substring(idx + marker.length).trim()
                if (marker.endsWith("que ")) return tail
                if (tail.isNotEmpty() && tail !in setOf("outra vez", "a mesma mensagem")) {
                    return tail
                }
            }
        }
        return ""
    }

    private fun otherSim(
        context: DialogueContext,
        sims: List<SimInfo>,
        preferredSimId: Int?
    ): ContextDecision {
        val ordered = SimPolicy.ordered(sims)
        if (ordered.isEmpty()) {
            return ContextDecision.Reply("Nao encontrei nenhum SIM ativo neste telefone.")
        }
        if (ordered.size == 1) {
            val only = ordered[0]
            return ContextDecision.Reply(
                "So ha um SIM ativo: ${SimPolicy.label(only, ordered)}. Nao ha outro SIM disponivel."
            )
        }
        val current = context.lastSimSubscriptionId
            ?: preferredSimId?.takeIf { it >= 0 }
        val chosen = ordered.firstOrNull { it.subscriptionId != current }
            ?: ordered.firstOrNull()
            ?: return ContextDecision.Reply("Nao ha outro SIM disponivel.")
        return ContextDecision.UseSim(chosen, SimPolicy.label(chosen, ordered))
    }

    private fun simIndexChoice(norm: String, sims: List<SimInfo>): ContextDecision? {
        if (sims.isEmpty()) return null
        val match = Regex("^(?:usa|escolhe|muda para|seleciona)\\s+(?:o\\s+)?sim\\s*([0-9]+)$")
            .matchEntire(norm) ?: return null
        val sim = SimPolicy.parseChoice(match.groupValues[1], sims) ?: return ContextDecision.Reply(
            "Esse SIM nao esta disponivel. " + SimPolicy.question(sims)
        )
        return ContextDecision.UseSim(sim, SimPolicy.label(sim, SimPolicy.ordered(sims)))
    }
}
