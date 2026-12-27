package com.kairo.android.control.permissions

import android.content.Context
import com.kairo.android.accessibility.KairoAccessibilityService
import com.kairo.android.accessibility.KairoNotificationService
import com.kairo.android.control.ActionPolicy

class PermissionGuard(private val context: Context) {
    fun canExecute(action: String): Boolean {
        if (!ActionPolicy.isAllowed(action)) return false
        return when (action) {
            "READ_SCREEN", "GO_BACK", "GO_HOME" -> KairoAccessibilityService.isEnabled(context)
            "READ_NOTIFICATIONS" -> KairoNotificationService.isEnabled(context)
            else -> true
        }
    }
}
