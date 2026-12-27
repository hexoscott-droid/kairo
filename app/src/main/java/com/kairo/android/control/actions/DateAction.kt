package com.kairo.android.control.actions

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DateAction {
    fun currentDate(): String {
        val sdf = SimpleDateFormat("EEEE, d 'de' MMMM 'de' yyyy", Locale("pt", "PT"))
        val d = sdf.format(Date())
        return "Hoje e $d, Senhor."
    }
}
