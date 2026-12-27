package com.kairo.android.control

import android.content.Context
import com.kairo.android.control.actions.AppLauncher
import com.kairo.android.control.actions.AppRegistry
import com.kairo.android.control.actions.DialerLauncher
import com.kairo.android.control.permissions.PermissionGuard

class ActionDispatcher(context: Context) {
    private val registry = AppRegistry(context)
    private val appLauncher = AppLauncher(context, registry)
    private val dialer = DialerLauncher(context)
    private val guard = PermissionGuard(context)

    fun execute(action: String, target: String): Result<String> {
        if (!guard.canExecute(action)) {
            return Result.failure(Exception("permissao em falta"))
        }
        return when (action) {
            "OPEN_APP" -> appLauncher.launch(target)
            "CALL" -> dialer.dial(target)
            "CLOSE_APP" -> Result.failure(Exception("fechar apps ainda nao suportado"))
            else -> Result.failure(Exception("acao desconhecida: $action"))
        }
    }
}
