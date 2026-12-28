package com.kairo.android.control.actions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.kairo.android.control.ActionPolicy

data class SimInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String,
    val iccId: String = ""
)

sealed class SimSelection {
    data class Selected(val sim: SimInfo) : SimSelection()
    object Default : SimSelection()
    data class NeedsChoice(val sims: List<SimInfo>) : SimSelection()
    data class NoSim(val message: String) : SimSelection()
}

/** Pure SIM choice rules, testable on the JVM. */
object SimPolicy {
    fun ordered(sims: List<SimInfo>): List<SimInfo> =
        sims.sortedWith(compareBy<SimInfo> { it.slotIndex }.thenBy { it.subscriptionId })

    /**
     * preferredId == null: ask when there are two or more SIMs.
     * preferredId == -1: use the Android default SIM (no phone account handle).
     */
    fun choose(sims: List<SimInfo>, preferredId: Int?): SimSelection {
        val ordered = ordered(sims)
        if (ordered.isEmpty()) {
            return SimSelection.NoSim("Nao encontrei nenhum SIM ativo neste telefone.")
        }
        if (preferredId == DEFAULT_SIM) return SimSelection.Default
        if (preferredId != null) {
            ordered.firstOrNull { it.subscriptionId == preferredId }?.let {
                return SimSelection.Selected(it)
            }
        }
        if (ordered.size == 1) return SimSelection.Selected(ordered[0])
        return SimSelection.NeedsChoice(ordered)
    }

    fun label(sim: SimInfo, all: List<SimInfo>): String {
        val ordered = ordered(all)
        val number = ordered.indexOfFirst { it.subscriptionId == sim.subscriptionId } + 1
        val base = if (number > 0) "SIM $number" else sim.displayName
        return if (sim.carrierName.isNotBlank() && !sim.carrierName.equals(base, ignoreCase = true)) {
            "$base (${sim.carrierName})"
        } else {
            base
        }
    }

    fun question(sims: List<SimInfo>): String {
        val parts = ordered(sims).mapIndexed { index, sim ->
            "${index + 1}: ${sim.displayName} (${sim.carrierName})"
        }
        return "Qual SIM quer usar? ${parts.joinToString("; ")}. Diga o numero do SIM ou cancelar."
    }

    /** Parse "1", "sim 1", "um", "primeiro", "segundo" against the real list. */
    fun parseChoice(text: String, sims: List<SimInfo>): SimInfo? {
        val ordered = ordered(sims)
        val norm = ActionPolicy.normalize(text)
            .replace("sim ", "")
            .replace("numero ", "")
            .replace("o ", "")
            .trim()
        if (norm.isEmpty()) return null
        val index = when (norm) {
            "1", "um", "primeiro", "primeiro sim" -> 1
            "2", "dois", "segundo", "segundo sim" -> 2
            "3", "tres", "terceiro", "terceiro sim" -> 3
            else -> norm.toIntOrNull()
        } ?: return null
        if (index !in 1..ordered.size) return null
        return ordered[index - 1]
    }

    /** Full status text: active SIMs, preferred SIM and alternatives. */
    fun status(sims: List<SimInfo>, preferredId: Int?): String {
        val ordered = ordered(sims)
        if (ordered.isEmpty()) return "Nao encontrei SIM ativos neste telefone."
        val parts = ordered.mapIndexed { index, sim ->
            val slot = if (sim.slotIndex >= 0) " na ranhura ${sim.slotIndex + 1}" else ""
            "${index + 1}. ${label(sim, ordered)}: ${sim.carrierName}$slot"
        }
        val preferred = when (preferredId) {
            null -> "Perguntar quando houver dois SIM."
            DEFAULT_SIM -> "SIM predefinido do Android."
            else -> {
                val found = ordered.firstOrNull { it.subscriptionId == preferredId }
                if (found != null) {
                    "${label(found, ordered)}."
                } else {
                    "Preferencia indisponivel. " +
                        "Alternativas: ${ordered.joinToString(", ") { label(it, ordered) }}."
                }
            }
        }
        return "SIM ativos: ${parts.joinToString("; ")}. Preferencia: $preferred"
    }

    const val DEFAULT_SIM = -1
}

/** Reads active SIMs and call accounts from the real Android services. */
class SimManager(private val context: Context) {
    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    fun activeSims(): Result<List<SimInfo>> {
        if (!hasPermission()) {
            return Result.failure(Exception("preciso de permissao de telefone para ler os SIM"))
        }
        return try {
            val manager = context.getSystemService(SubscriptionManager::class.java)
                ?: return Result.failure(Exception("o Android nao tem servico de SIM"))
            @Suppress("MissingPermission")
            val list: List<SubscriptionInfo> = manager.activeSubscriptionInfoList ?: emptyList()
            val sims = list.map { info ->
                val slot = info.simSlotIndex
                val fallbackName = if (slot >= 0) "SIM ${slot + 1}" else "SIM"
                val name = info.displayName?.toString()?.trim().orEmpty().ifBlank { fallbackName }
                SimInfo(
                    subscriptionId = info.subscriptionId,
                    slotIndex = slot,
                    displayName = name,
                    carrierName = info.carrierName?.toString()?.trim().orEmpty()
                        .ifBlank { "operador desconhecido" },
                    iccId = info.iccId.orEmpty()
                )
            }
            Result.success(SimPolicy.ordered(sims))
        } catch (e: SecurityException) {
            Result.failure(Exception("permissao de telefone em falta para ler os SIM"))
        } catch (e: Exception) {
            Result.failure(Exception("nao consegui ler os SIM deste telefone"))
        }
    }

    fun callAccounts(): Result<List<PhoneAccountHandle>> {
        return try {
            val telecom = context.getSystemService(TelecomManager::class.java)
                ?: return Result.failure(Exception("o Android nao tem servico de chamadas"))
            @Suppress("MissingPermission")
            val accounts = try {
                telecom.callCapablePhoneAccounts
            } catch (e: SecurityException) {
                emptyList<PhoneAccountHandle>()
            }
            Result.success(accounts ?: emptyList())
        } catch (e: Exception) {
            Result.failure(Exception("nao consegui ler as contas de chamada"))
        }
    }

    /** Match the chosen SIM to a real Telecom call account. Never guesses. */
    fun phoneAccountFor(sim: SimInfo): PhoneAccountHandle? {
        val accounts = callAccounts().getOrNull().orEmpty()
        val telecom = context.getSystemService(TelecomManager::class.java)
        accounts.firstOrNull { handle ->
            handle.id == sim.iccId ||
                handle.id == sim.subscriptionId.toString() ||
                handle.id == sim.slotIndex.toString() ||
                telecom?.getPhoneAccount(handle)?.label?.toString()
                    ?.contains(sim.displayName, ignoreCase = true) == true
        }?.let { return it }
        if (accounts.size == 1) return accounts[0]
        return null
    }

    fun describe(): Result<String> {
        val sims = activeSims().getOrElse { return Result.failure(it) }
        if (sims.isEmpty()) return Result.success("Nao encontrei SIM ativos neste telefone.")
        val parts = sims.mapIndexed { index, sim ->
            val slot = if (sim.slotIndex >= 0) " (ranhura ${sim.slotIndex + 1})" else ""
            "${index + 1}. ${sim.displayName}: ${sim.carrierName}$slot"
        }
        return Result.success("SIM ativos: ${parts.joinToString("; ")}.")
    }
}

/** User preference for the SIM used by KAIRO calls. */
class SimPreferences(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("kairo_sim_preferences", Context.MODE_PRIVATE)

    /** null = ask when there are several SIMs; -1 = Android default SIM. */
    fun preferredSubscriptionId(): Int? {
        if (!prefs.contains(KEY)) return null
        return prefs.getInt(KEY, SimPolicy.DEFAULT_SIM)
    }

    fun savePreferredSubscriptionId(subscriptionId: Int?) {
        if (subscriptionId == null) {
            prefs.edit().remove(KEY).commit()
        } else {
            prefs.edit().putInt(KEY, subscriptionId).commit()
        }
    }

    companion object {
        private const val KEY = "preferred_subscription_id"
    }
}
