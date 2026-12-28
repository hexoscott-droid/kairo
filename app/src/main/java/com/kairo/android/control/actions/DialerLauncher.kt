package com.kairo.android.control.actions

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

class DialerLauncher(private val context: Context) {

    fun dial(target: String): Result<String> {
        val cleaned = target.replace(Regex("[^0-9+]"), "")
        if (cleaned.length < 3) {
            return Result.failure(Exception("nao tenho numero para '$target'"))
        }
        return try {
            val intent = Intent(Intent.ACTION_DIAL).apply {
                data = Uri.parse("tel:$cleaned")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Log.d("KAIRO-CTRL", "Discador aberto com $cleaned")
            Result.success("Discador aberto com $cleaned. Toque em ligar para confirmar.")
        } catch (e: Exception) {
            Result.failure(Exception("nao encontrei o discador"))
        }
    }
}
