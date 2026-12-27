package com.kairo.android.control.actions

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import com.kairo.android.control.ActionPolicy

/**
 * Open the clock app with an alarm draft. The clock app keeps its normal
 * confirmation screen (EXTRA_SKIP_UI=false).
 */
class AlarmLauncher(private val context: Context) {
    fun prepare(time: String): Result<String> {
        val parsed = ActionPolicy.parseAlarmTime(time)
            ?: return Result.failure(Exception("hora invalida: $time"))
        val (hour, minute) = parsed
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                putExtra(AlarmClock.EXTRA_MESSAGE, "KAIRO")
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(
                "Alarme preparado para as ${ActionPolicy.formatAlarmTime(hour, minute)}. " +
                    "Confirme no relogio."
            )
        } catch (e: Exception) {
            Result.failure(Exception("nao encontrei uma aplicacao de alarmes"))
        }
    }
}
