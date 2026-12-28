package com.kairo.android

import android.content.Context
import com.kairo.android.api.ChatMessage
import org.json.JSONArray
import org.json.JSONObject

/**
 * Small private conversation log so the visible conversation and the VPS
 * context can continue after the process is recreated. It never stores the
 * API token or other secrets.
 */
class ConversationStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): List<ChatMessage> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val role = obj.optString("role", "")
                val content = obj.optString("content", "").trim()
                if ((role == "user" || role == "assistant") && content.isNotEmpty()) {
                    ChatMessage(role, content)
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(messages: List<ChatMessage>) {
        val kept = messages
            .filter { it.content.isNotBlank() && (it.role == "user" || it.role == "assistant") }
            .takeLast(MAX_MESSAGES)
        val array = JSONArray()
        for (message in kept) {
            array.put(JSONObject().apply {
                put("role", message.role)
                put("content", message.content.take(MAX_MESSAGE_CHARS))
            })
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    private companion object {
        const val PREFS = "kairo_conversation"
        const val KEY = "messages"
        const val MAX_MESSAGES = 12
        const val MAX_MESSAGE_CHARS = 2000
    }
}
