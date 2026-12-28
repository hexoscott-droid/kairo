package com.kairo.android.control.actions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.util.Log
import com.kairo.android.control.permissions.PermissionGuard

/**
 * Chamada pela API oficial (ACTION_CALL) com o SIM escolhido.
 * Sem CALL_PHONE nao ha chamada direta: abre o marcador com o numero e diz isso.
 * O resultado so e "iniciada" se a Activity de chamada arrancar sem excecao.
 */
class CallAction(private val context: Context) {
    private val guard = PermissionGuard(context)

    fun call(phone: String, simIndex: Int): Result<String> {
        val number = phone.filter { it.isDigit() || it == '+' }
        if (number.length < 5) return failure("numero invalido")

        if (!guard.isGranted(Manifest.permission.CALL_PHONE)) {
            return DialerLauncher(context).dial(number).map {
                "Nao tenho permissao para ligar diretamente. Abri o marcador com $number. Toque em chamar."
            }
        }

        val handle = handleFor(simIndex)
        val simText = if (handle != null) " pelo SIM ${simIndex + 1}" else ""
        val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (handle != null) putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
        }
        return try {
            context.startActivity(intent)
            Log.d("KAIRO-CTRL", "Chamada iniciada para $number$simText")
            Result.success("Iniciei a chamada para $number$simText.")
        } catch (e: SecurityException) {
            failure("o sistema recusou a chamada")
        } catch (e: Exception) {
            failure("nao consegui iniciar a chamada")
        }
    }

    private fun handleFor(simIndex: Int): PhoneAccountHandle? {
        if (simIndex < 0) return null
        return DeviceSnapshot.simHandles(context).getOrNull(simIndex)
    }
}

internal fun failure(msg: String): Result<String> = Result.failure(Exception(msg))
