package com.kairo.android.control.actions

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import java.util.TimeZone

/**
 * Fires when a KAIRO alarm reaches its time. A one-shot alarm is removed from
 * storage so "quanto falta" never reports it again as tomorrow's alarm.
 * Repeating alarms are rescheduled with their new real trigger.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_FIRE) return
        val id = intent.getIntExtra(EXTRA_ID, -1)
        val hour = intent.getIntExtra(EXTRA_HOUR, 0)
        val minute = intent.getIntExtra(EXTRA_MINUTE, 0)
        val repeat = intent.getBooleanExtra(EXTRA_REPEAT, false)
        val entry = AlarmEntry(id, hour, minute, repeat)
        val storage = SharedPrefsAlarmStorage(context)
        val stored = storage.load()
        if (repeat && id > 0) {
            val next = AlarmTime.nextTriggerMillis(
                hour,
                minute,
                System.currentTimeMillis() + 60_000L,
                TimeZone.getDefault()
            )
            val updated = entry.copy(triggerAtMillis = next)
            if (AlarmManagerBackend(context).schedule(updated, next)) {
                storage.save(stored.map { if (it.id == id) updated else it })
            }
        } else {
            storage.save(stored.filterNot { it.id == id })
        }
        showNotification(context, entry)
    }

    private fun showNotification(context: Context, entry: AlarmEntry) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Alarmes KAIRO",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setSound(
                    sound,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent()
        val contentIntent = PendingIntent.getActivity(
            context,
            entry.id,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Alarme KAIRO")
            .setContentText("Sao ${entry.timeText}.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setSound(sound)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        try {
            manager.notify(entry.id, notification)
        } catch (e: SecurityException) {
            // Notification permission missing: the alarm still fired.
        }
    }

    companion object {
        const val ACTION_FIRE = "com.kairo.android.action.ALARM"
        const val EXTRA_ID = "alarm_id"
        const val EXTRA_HOUR = "alarm_hour"
        const val EXTRA_MINUTE = "alarm_minute"
        const val EXTRA_REPEAT = "alarm_repeat"
        private const val CHANNEL_ID = "kairo_alarm"
    }
}
