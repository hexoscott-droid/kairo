package com.kairo.android.control.context

import com.kairo.android.control.StructuredIntent

/**
 * Short-lived conversational memory used to resolve follow-up references like
 * "abre aquela aplicacao", "liga-lhe" or "usa o outro SIM". It stores only
 * the last app/recipient/message/action, never passwords or tokens.
 */
data class DialogueContext(
    var lastApp: String = "",
    var lastRecipient: String = "",
    var lastRecipientNumber: String = "",
    var lastMessage: String = "",
    var lastIntent: String = "",
    var lastAlarm: String = "",
    var lastSimSubscriptionId: Int? = null,
    var lastSimLabel: String = "",
    var lastPlanId: String = "",
    var lastTaskRequest: String = "",
    var lastSearchQuery: String = ""
)

object DialogueContextRules {
    /** Update the dialogue context from an action that was really executed. */
    fun recordIntent(context: DialogueContext, intent: StructuredIntent, success: Boolean) {
        if (!success) return
        context.lastIntent = intent.action
        when (intent.action) {
            "OPEN_APP" -> context.lastApp = intent.target
            "CALL" -> {
                context.lastRecipient = intent.target
                context.lastRecipientNumber = intent.target
            }
            "PREPARE_MESSAGE" -> {
                if (intent.target.isNotBlank()) {
                    context.lastRecipientNumber = intent.target
                }
                if (intent.message.isNotBlank()) context.lastMessage = intent.message
            }
            "SET_ALARM", "ALARM_REMAINING" -> if (intent.target.isNotBlank()) {
                context.lastAlarm = intent.target
            }
            "WEB_SEARCH" -> context.lastSearchQuery = intent.target
        }
    }

    fun recordRecipientName(context: DialogueContext, name: String) {
        if (name.isNotBlank()) context.lastRecipient = name
    }
}
