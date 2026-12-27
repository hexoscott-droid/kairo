package com.kairo.android.control.actions

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TimeAction {
    fun currentTime(): String {
        val sdf = SimpleDateFormat("HH:mm", Locale("pt", "PT"))
        val t = sdf.format(Date())
        return "Sao $t, Senhor."
    }
}
