package com.kairo.android.control.permissions

import android.content.Context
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
            else -> true
        }
    }

    fun missingMessage(action: String): String = when (action) {
        "READ_SCREEN", "GO_BACK", "GO_HOME" ->
            "o servico de acessibilidade nao esta ativo"
        "READ_NOTIFICATIONS" ->
            "o acesso as notificacoes nao esta ativo"
        else -> "permissao em falta"
    }
}

class PermissionGuard(private val context: Context) {
    fun canExecute(action: String): Boolean = PermissionPolicy.canExecute(
        action,
        accessibilityEnabled = KairoAccessibilityService.isEnabled(context),
        notificationAccessEnabled = KairoNotificationService.isEnabled(context)
    )
}
