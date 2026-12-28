package com.kairo.android.control.context

import android.content.Context

/** Saves the small follow-up context in private preferences. */
class DialogueContextStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("kairo_dialogue_context", Context.MODE_PRIVATE)

    fun load(): DialogueContext = DialogueContext(
        lastApp = prefs.getString("last_app", "").orEmpty(),
        lastRecipient = prefs.getString("last_recipient", "").orEmpty(),
        lastRecipientNumber = prefs.getString("last_recipient_number", "").orEmpty(),
        lastMessage = prefs.getString("last_message", "").orEmpty(),
        lastIntent = prefs.getString("last_intent", "").orEmpty(),
        lastAlarm = prefs.getString("last_alarm", "").orEmpty(),
        lastSimSubscriptionId = if (prefs.contains("last_sim_id")) {
            prefs.getInt("last_sim_id", -1)
        } else {
            null
        },
        lastSimLabel = prefs.getString("last_sim_label", "").orEmpty(),
        lastPlanId = prefs.getString("last_plan_id", "").orEmpty(),
        lastTaskRequest = prefs.getString("last_task_request", "").orEmpty(),
        lastSearchQuery = prefs.getString("last_search_query", "").orEmpty()
    )

    fun save(context: DialogueContext) {
        prefs.edit()
            .putString("last_app", context.lastApp)
            .putString("last_recipient", context.lastRecipient)
            .putString("last_recipient_number", context.lastRecipientNumber)
            .putString("last_message", context.lastMessage)
            .putString("last_intent", context.lastIntent)
            .putString("last_alarm", context.lastAlarm)
            .apply {
                val simId = context.lastSimSubscriptionId
                if (simId == null) remove("last_sim_id") else putInt("last_sim_id", simId)
            }
            .putString("last_sim_label", context.lastSimLabel)
            .putString("last_plan_id", context.lastPlanId)
            .putString("last_task_request", context.lastTaskRequest)
            .putString("last_search_query", context.lastSearchQuery)
            .apply()
    }
}
