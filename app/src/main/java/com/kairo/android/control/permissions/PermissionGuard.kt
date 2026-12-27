package com.kairo.android.control.permissions

import android.content.Context

class PermissionGuard(private val context: Context) {
    // v1.0: OPEN_APP e ACTION_DIAL nao precisam de permissao
    fun canExecute(action: String): Boolean = true
}
