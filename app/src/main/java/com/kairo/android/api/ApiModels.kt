package com.kairo.android.api

enum class ApiMode {
    /** API indicada na VPS: GET /health e POST /api/chat com Bearer token. */
    SIMPLE,
    /** API privada da FASE 1: /api/v1/... com registo de dispositivo. */
    V1
}

data class ServerHealth(
    val status: String,
    val ollamaReachable: Boolean,
    val modelAvailable: Boolean,
    val model: String,
    val mode: ApiMode = ApiMode.V1,
    val aiAvailable: Boolean = ollamaReachable && modelAvailable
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

data class ChatMessage(
    val role: String,
    val content: String
)

data class ChatReply(
    val reply: String,
    val model: String,
    val conversationId: String,
    val done: Boolean = true,
    val requestId: String = "",
    val structured: Boolean = true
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
    val model: String,
    /** Structured tool chosen by the AI (validated again on Android). */
    val toolName: String = "",
    val toolArguments: Map<String, String> = emptyMap()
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

/** One-time code shown by the device that starts a secure pairing. */
data class PairingRequest(
    val pairingId: String,
    val code: String,
    val targetDeviceId: String,
    val expiresAt: Long
)

/** A pairing known to this device. Revocation is allowed from either side. */
data class PairingInfo(
    val pairingId: String,
    val role: String,
    val peerDeviceId: String,
    val peerDeviceName: String,
    val status: String,
    val createdAt: Long,
    val approvedAt: Long,
    val revokedAt: Long,
    val codeExpiresAt: Long,
    val online: Boolean = false
)

data class RemoteTaskInfo(
    val taskId: String,
    val fromDeviceId: String,
    val fromDeviceName: String,
    val tool: String,
    val arguments: Map<String, String>,
    val createdAt: Long,
    val expiresAt: Long
)

data class RemoteSendResult(
    val taskId: String,
    val status: String,
    val targetOnline: Boolean,
    val expiresAt: Long,
    val duplicate: Boolean
)

data class RemoteHistoryItem(
    val taskId: String,
    val direction: String,
    val fromDeviceName: String,
    val toDeviceName: String,
    val tool: String,
    val status: String,
    val resultMessage: String,
    val createdAt: Long,
    val completedAt: Long,
    val targetOnline: Boolean
)

data class ToolSelection(
    val name: String,
    val arguments: Map<String, String>,
    val model: String,
    val requestId: String
)
