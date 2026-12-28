package com.kairo.android.control.tools

/** A remote task received from a paired phone. */
data class RemoteTask(
    val taskId: String,
    val fromDeviceId: String,
    val fromDeviceName: String,
    val tool: String,
    val arguments: Map<String, String>,
    val createdAt: Long,
    val expiresAt: Long
)

/**
 * Local authorization gate for remote tasks. Nothing runs unless the owner
 * enabled remote tasks and explicitly authorized that tool on this phone.
 * Remote calls, messages and other external actions are never in the list.
 */
class RemoteTaskGate(
    private val enabled: Boolean,
    private val authorizedTools: Set<String>
) {
    fun check(task: RemoteTask, now: Long): String? {
        if (!enabled) return "tarefas remotas estao desativadas neste telefone"
        if (task.expiresAt > 0L && now > task.expiresAt) return "a tarefa expirou"
        if (task.tool !in ToolCatalog.remoteAllowed) {
            return "esta ferramenta nao pode ser executada remotamente"
        }
        if (task.tool !in authorizedTools) {
            return "o proprietario deste telefone nao autorizou ${task.tool}"
        }
        val call = ToolCall(task.tool, task.arguments)
        return ToolCatalog.validate(call)
    }

    companion object {
        /** Remote information tools the user can authorize in the control panel. */
        val authorizable: List<String> = ToolCatalog.remoteAllowed.toList()
    }
}
