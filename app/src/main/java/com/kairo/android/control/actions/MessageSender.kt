package com.kairo.android.control.actions

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Prepara a mensagem na aplicacao correspondente (WhatsApp ou SMS).
 * Nao envia sozinho: o utilizador confirma o envio na aplicacao. Por isso a resposta
 * diz que a mensagem esta preparada, e nunca que foi entregue.
 */
class MessageSender(private val context: Context) {

    fun send(channel: String, phone: String, text: String): Result<String> {
        val number = phone.filter { it.isDigit() || it == '+' }
        if (number.isEmpty() || text.isBlank()) return failure("faltam o numero ou o texto")
        return when (channel) {
            "whatsapp" -> openWhatsApp(number, text)
            "sms" -> openSms(number, text)
            else -> failure("canal desconhecido: $channel")
        }
    }

    private fun openWhatsApp(number: String, text: String): Result<String> {
        val digits = number.removePrefix("+")
        val link = Uri.parse("https://wa.me/$digits?text=${Uri.encode(text)}")
        val pm = context.packageManager
        val preferred = Intent(Intent.ACTION_VIEW, link).setPackage("com.whatsapp")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val target = if (preferred.resolveActivity(pm) != null) preferred
                     else Intent(Intent.ACTION_VIEW, link).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(target)
            Result.success(PREPARED)
        } catch (e: ActivityNotFoundException) {
            failure("nao encontrei o WhatsApp neste telefone")
        }
    }

    private fun openSms(number: String, text: String): Result<String> {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number"))
            .putExtra("sms_body", text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) {
            return failure("nao encontrei nenhuma aplicacao de mensagens")
        }
        return try {
            context.startActivity(intent)
            Result.success(PREPARED)
        } catch (e: ActivityNotFoundException) {
            failure("nao encontrei nenhuma aplicacao de mensagens")
        }
    }

    companion object {
        const val PREPARED = "Preparei a mensagem. Toque em enviar na aplicacao para concluir o envio."
    }
}
