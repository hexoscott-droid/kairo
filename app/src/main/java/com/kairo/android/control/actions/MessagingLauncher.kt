package com.kairo.android.control.actions

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Prepare an SMS in the phone's messaging app. KAIRO never sends the message
 * itself: the user confirms and presses send in the real app.
 */
class MessagingLauncher(private val context: Context) {
    fun prepare(number: String, message: String, app: String = ""): Result<String> {
        val cleaned = number.replace(Regex("[^0-9+]"), "")
        if (cleaned.length < 3) {
            return Result.failure(Exception("nao tenho numero para o destinatario"))
        }
        if (message.isBlank()) {
            return Result.failure(Exception("mensagem vazia"))
        }
        val hint = app.trim().lowercase()
        if (hint in WHATSAPP_ALIASES) {
            val whatsapp = prepareWhatsApp(cleaned, message)
            if (whatsapp != null) return whatsapp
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

    /**
     * Opens the real WhatsApp chat with the number and pre-filled text. The
     * user still presses send in WhatsApp; KAIRO never sends silently.
     */
    private fun prepareWhatsApp(number: String, message: String): Result<String>? {
        val pkg = "com.whatsapp"
        return try {
            context.packageManager.getLaunchIntentForPackage(pkg) ?: return null
            val digits = number.replace(Regex("[^0-9]"), "")
            if (digits.length < 6) return null
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://wa.me/$digits?text=" + Uri.encode(message))
            ).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(
                "Mensagem para $number preparada no WhatsApp. " +
                    "Reveja e toque em enviar no WhatsApp."
            )
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        val WHATSAPP_ALIASES = setOf("whatsapp", "whatsap", "zap", "zapzap", "watsap", "whats")
    }
}
