package com.kairo.android.control.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Verificacoes reais de permissao. So sao pedidas as permissoes que as funcionalidades usam:
 *  - RECORD_AUDIO: reconhecimento de voz
 *  - CALL_PHONE: iniciar chamadas diretamente (sem isto abre o marcador)
 *  - READ_PHONE_STATE: listar os SIM (contas de chamada)
 *  - Acesso a notificacoes: concedido pelo utilizador nas definicoes (nao e uma permissao runtime)
 */
class PermissionGuard(private val context: Context) {

    fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun notificationAccessGranted(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun missingRuntimePermissions(): List<String> =
        RUNTIME_PERMISSIONS.filter { !isGranted(it) }

    companion object {
        val RUNTIME_PERMISSIONS = listOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE
        )
    }
}
