package com.kairo.android.control.tools

import android.content.Context
import org.json.JSONArray

/**
 * Local owner authorization for remote tasks. Disabled by default; even when
 * enabled, only the tools the owner ticks are accepted. Received task ids are
 * remembered so the same task is never executed twice.
 */
class RemotePreferences(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("kairo_remote_tasks", Context.MODE_PRIVATE)

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun authorizedTools(): Set<String> {
        val raw = prefs.getString(KEY_TOOLS, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            val result = LinkedHashSet<String>()
            for (i in 0 until array.length()) {
                val name = array.optString(i, "")
                if (name in ToolCatalog.remoteAllowed) result.add(name)
            }
            result
        } catch (e: Exception) {
            emptySet()
        }
    }

    fun setAuthorizedTools(tools: Set<String>) {
        val allowed = tools.filter { it in ToolCatalog.remoteAllowed }
        prefs.edit().putString(KEY_TOOLS, JSONArray(allowed).toString()).apply()
    }

    /** Returns true only the first time this task id is marked. */
    fun markExecuted(taskId: String): Boolean {
        val current = executedIds()
        if (taskId in current) return false
        val updated = (current + taskId).takeLast(200)
        prefs.edit().putString(KEY_EXECUTED, JSONArray(updated).toString()).apply()
        return true
    }

    fun wasExecuted(taskId: String): Boolean = taskId in executedIds()

    private fun executedIds(): List<String> {
        val raw = prefs.getString(KEY_EXECUTED, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { array.optString(it, "") }.filter { it.isNotEmpty() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_TOOLS = "tools"
        const val KEY_EXECUTED = "executed"
    }
}
