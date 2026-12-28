package com.kairo.android.control.actions

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.TimeZone

/** Re-registers KAIRO alarms after a device reboot (AlarmManager clears them). */
class AlarmBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val storage = SharedPrefsAlarmStorage(context)
        val backend = AlarmManagerBackend(context)
        val now = System.currentTimeMillis()
        for (entry in storage.load()) {
            val trigger = AlarmTime.nextTriggerMillis(
                entry.hour,
                entry.minute,
                now,
                TimeZone.getDefault()
            )
            backend.schedule(entry, trigger)
        }
    }
}
