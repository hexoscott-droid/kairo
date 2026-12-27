package com.kairo.android.control.actions

import android.content.Context
import android.content.Intent
import android.util.Log

class AppLauncher(
    private val context: Context,
    private val registry: AppRegistry
) {
    fun launch(target: String): Result<String> {
        val pkg = registry.resolve(target)
            ?: return Result.failure(Exception("app '$target' nao encontrada"))
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return Result.failure(Exception("sem intent de lancamento para $pkg"))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            Log.d("KAIRO-CTRL", "App lancada: $pkg")
            Result.success(pkg)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
