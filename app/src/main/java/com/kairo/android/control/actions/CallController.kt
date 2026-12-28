package com.kairo.android.control.actions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat

/**
 * Places a call through the official Telecom API. The SIM is selected by
 * passing the matching PhoneAccountHandle. If the account cannot be matched
 * to the chosen SIM, the call is refused instead of using another SIM silently.
 */
class CallController(private val context: Context) {
    private val simManager = SimManager(context)
    private val dialer = DialerLauncher(context)

    fun hasCallPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED

    fun placeCall(number: String, simSubscriptionId: Int?, simLabel: String): Result<String> {
        val cleaned = number.replace(Regex("[^0-9+]"), "")
        if (cleaned.length < 3) {
            return Result.failure(Exception("nao tenho numero para '$number'"))
        }
        if (!hasCallPermission()) {
            // The dialer fallback cannot choose a SIM. Be explicit about it.
            return dialer.dial(cleaned)
        }
        val sims = simManager.activeSims().getOrNull()
        val chosenSim = simSubscriptionId?.let { id ->
            sims?.firstOrNull { it.subscriptionId == id }
        }
        if (simSubscriptionId != null && chosenSim == null) {
            return Result.failure(Exception("o SIM escolhido ja nao esta ativo"))
        }
        val handle = if (chosenSim != null) {
            simManager.phoneAccountFor(chosenSim)
                ?: return Result.failure(
                    Exception("nao consegui associar o SIM escolhido a uma conta de chamada")
                )
        } else {
            null
        }
        val telecom = context.getSystemService(TelecomManager::class.java)
            ?: return Result.failure(Exception("o Android nao tem servico de chamadas"))
        val extras = Bundle()
        if (handle != null) {
            extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
        }
        val shownLabel = simLabel.ifBlank {
            if (chosenSim != null) SimPolicy.label(chosenSim, sims.orEmpty())
            else "SIM predefinido do Android"
        }
        return try {
            telecom.placeCall(Uri.fromParts("tel", cleaned, null), extras)
            val inCall = try {
                telecom.isInCall
            } catch (e: Exception) {
                false
            }
            if (inCall) {
                Result.success("Chamada iniciada para $cleaned usando $shownLabel.")
            } else {
                Result.success("Chamada entregue ao Android para $cleaned usando $shownLabel.")
            }
        } catch (e: SecurityException) {
            Result.failure(Exception("permissao de chamadas em falta"))
        } catch (e: Exception) {
            Result.failure(Exception("o Android nao aceitou a chamada: ${e.message ?: "erro"}"))
        }
    }

}
