package com.kairo.android.control.actions

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.kairo.android.control.routines.AndroidRoutineScheduler
import java.util.TimeZone

/** Re-registers KAIRO alarms after a device reboot (AlarmManager clears them). */
class AlarmBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        val storage = SharedPrefsAlarmStorage(context)
        val backend = AlarmManagerBackend(context)
        val now = System.currentTimeMillis()
        val kept = ArrayList<AlarmEntry>()
        for (entry in storage.load()) {
            if (!entry.repeatDaily && entry.triggerAtMillis > 0L && entry.triggerAtMillis <= now) {
                // A one-shot alarm that was due before the reboot is not
                // silently moved to tomorrow.
                continue
            }
            val trigger = AlarmTime.nextTriggerMillis(
                entry.hour,
                entry.minute,
                now,
                TimeZone.getDefault()
            )
            val updated = entry.copy(triggerAtMillis = trigger)
            if (backend.schedule(updated, trigger)) kept.add(updated)
        }
        storage.save(kept)

        // Timers are also AlarmManager alarms; reschedule only those whose
        // real end time is still in the future. Expired timers are not moved.
        val timerStorage = SharedPrefsTimerStorage(context)
        val timerBackend = AlarmTimerBackend(context)
        val timerNow = System.currentTimeMillis()
        val activeTimers = ArrayList<TimerEntry>()
        for (timer in timerStorage.load()) {
            if (timer.endsAtMillis <= timerNow) continue
            if (timerBackend.schedule(timer.id, timer.endsAtMillis)) {
                activeTimers.add(timer)
            }
        }
        timerStorage.save(activeTimers)

        // Daily routines also use AlarmManager and must be restored after boot.
        AndroidRoutineScheduler.rescheduleAll(context)
    }
}
