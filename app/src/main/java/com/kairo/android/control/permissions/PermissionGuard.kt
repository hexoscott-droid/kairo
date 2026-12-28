package com.kairo.android.control.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.kairo.android.accessibility.KairoAccessibilityService
import com.kairo.android.accessibility.KairoNotificationService
import com.kairo.android.control.ActionPolicy

/** Pure permission rules, so failures can be tested without Android. */
object PermissionPolicy {
    fun canExecute(
        action: String,
        accessibilityEnabled: Boolean,
        notificationAccessEnabled: Boolean
    ): Boolean {
        if (!ActionPolicy.isAllowed(action)) return false
        return when (action) {
            "READ_SCREEN", "GO_BACK", "GO_HOME" -> accessibilityEnabled
            "READ_NOTIFICATIONS" -> notificationAccessEnabled
            // CALL_PHONE / READ_PHONE_STATE are checked by CallController and
            // SimManager; the user can still fall back to the dialer.
            else -> true
        }
    }

    fun missingMessage(action: String): String = when (action) {
        "READ_SCREEN", "GO_BACK", "GO_HOME" ->
            "o servico de acessibilidade nao esta ativo"
        "READ_NOTIFICATIONS" ->
            "o acesso as notificacoes nao esta ativo"
        "CALL" -> "permissao de chamadas em falta"
        "GET_SIM_INFO" -> "permissao de telefone em falta"
        else -> "permissao em falta"
    }
}

class PermissionGuard(private val context: Context) {
    fun canExecute(action: String): Boolean = PermissionPolicy.canExecute(
        action,
        accessibilityEnabled = KairoAccessibilityService.isEnabled(context),
        notificationAccessEnabled = KairoNotificationService.isEnabled(context)
    )

    fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED

    fun hasCallPermission(): Boolean = hasPermission(Manifest.permission.CALL_PHONE)

    fun hasPhoneStatePermission(): Boolean = hasPermission(Manifest.permission.READ_PHONE_STATE)
}
