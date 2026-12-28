package com.kairo.android

/** Small in-memory status shared between the main screen and the panel. */
object KairoRuntime {
    @Volatile
    var voiceSessionActive: Boolean = false

    @Volatile
    var taskDescription: String = ""

    @Volatile
    var listeningState: String = "Pronto"
}
