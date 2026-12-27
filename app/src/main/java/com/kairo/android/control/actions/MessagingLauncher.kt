package com.kairo.android.control.actions

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Prepare an SMS in the phone's messaging app. KAIRO never sends the message
 * itself: the user confirms and presses send in the real app.
 */
class MessagingLauncher(private val context: Context) {
    fun prepare(number: String, message: String): Result<String> {
        val cleaned = number.replace(Regex("[^0-9+]"), "")
        if (cleaned.length < 3) {
            return Result.failure(Exception("nao tenho numero para o destinatario"))
        }
        if (message.isBlank()) {
            return Result.failure(Exception("mensagem vazia"))
        }
        return try {
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("smsto:$cleaned")
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(
                "Mensagem para $cleaned preparada na aplicacao de SMS. " +
                    "Confirme e toque em enviar no ecra."
            )
        } catch (e: Exception) {
            Result.failure(Exception("nao encontrei uma aplicacao de mensagens"))
        }
    }
}
