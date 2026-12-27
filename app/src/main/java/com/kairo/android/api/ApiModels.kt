package com.kairo.android.api

data class ServerHealth(
    val status: String,
    val ollamaReachable: Boolean,
    val modelAvailable: Boolean,
    val model: String
)

data class DeviceRegistration(
    val deviceId: String,
    val token: String,
    val expiresAt: Long,
    val expiresIn: Long
)

data class DeviceValidation(
    val deviceId: String,
    val deviceName: String,
    val expiresAt: Long,
    val expiresIn: Long,
    val renewed: Boolean,
    val token: String?
)

data class ChatReply(
    val reply: String,
    val model: String,
    val conversationId: String
)

data class IntentResult(
    val intent: String,
    val application: String,
    val target: String,
    val recipient: String,
    val message: String,
    val query: String,
    val requiresConfirmation: Boolean,
    val confidence: Double,
    val model: String
)

data class DeviceStatus(
    val deviceId: String,
    val deviceName: String,
    val createdAt: Long,
    val lastSeen: Long,
    val expiresAt: Long,
    val requestsPerMinute: Int,
    val maxMessageChars: Int
)
