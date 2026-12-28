package com.kairo.android.api

/**
 * Builds the message list for POST /api/chat.
 *
 * The Node API accepts between 1 and 12 messages, only user/assistant roles,
 * and the last message must be from the user. Older context is folded into a
 * short summary inside the current user message instead of being sent whole.
 */
object ChatHistoryBuilder {
    const val MAX_API_MESSAGES = 12
    const val MIN_API_MESSAGES = 1
    private const val MAX_SUMMARY_CHARS = 600
    private const val MAX_SUMMARY_TURN_CHARS = 120

    fun build(
        history: List<ChatMessage>,
        currentUser: String,
        limit: Int = MAX_API_MESSAGES
    ): List<ChatMessage> {
        require(limit >= 2) { "limite de mensagens invalido" }
        val current = currentUser.trim()
        require(current.isNotEmpty()) { "A mensagem actual esta vazia." }
        val clean = normalize(history)
        val slots = limit - 1
        val kept = if (clean.size > slots) clean.takeLast(slots) else clean
        val dropped = if (clean.size > slots) clean.dropLast(slots) else emptyList()
        val result = ArrayList<ChatMessage>(limit)
        result.addAll(kept)
        val text = if (dropped.isEmpty()) {
            current
        } else {
            "[Resumo do contexto anterior: ${summarize(dropped)}]\n\n$current"
        }
        result.add(ChatMessage("user", text))
        return sanitize(result, limit)
    }

    /**
     * Enforce the API contract on any message list: 1..limit messages, roles
     * user/assistant only, non-empty content, last message from the user.
     */
    fun sanitize(
        messages: List<ChatMessage>,
        limit: Int = MAX_API_MESSAGES
    ): List<ChatMessage> {
        require(limit >= MIN_API_MESSAGES) { "limite de mensagens invalido" }
        val clean = normalize(messages)
        require(clean.isNotEmpty()) { "Nao ha mensagens para enviar." }
        var window = if (clean.size > limit) clean.takeLast(limit) else clean
        while (window.isNotEmpty() && window.last().role != "user") {
            window = window.dropLast(1)
        }
        require(window.isNotEmpty()) { "A ultima mensagem tem de ser do utilizador." }
        return window
    }

    private fun normalize(messages: List<ChatMessage>): List<ChatMessage> =
        messages.mapNotNull { message ->
            val role = message.role.trim().lowercase()
            val content = message.content.trim()
            if ((role == "user" || role == "assistant") && content.isNotEmpty()) {
                ChatMessage(role, content)
            } else {
                null
            }
        }

    private fun summarize(messages: List<ChatMessage>): String {
        val turns = ArrayList<String>()
        var budget = MAX_SUMMARY_CHARS
        for (message in messages.asReversed()) {
            val speaker = if (message.role == "assistant") "KAIRO" else "Utilizador"
            val body = message.content.replace(Regex("\\s+"), " ").take(MAX_SUMMARY_TURN_CHARS)
            val line = "$speaker: $body"
            if (line.length > budget) {
                if (turns.isEmpty() && budget > 20) {
                    turns.add(line.take(budget))
                }
                break
            }
            turns.add(line)
            budget -= line.length + 2
        }
        return turns.asReversed().joinToString(" | ")
    }
}
