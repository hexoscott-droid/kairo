package com.kairo.android.control.actions

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

/** Persistent list of alarms created by KAIRO, stored on the device. */
class SharedPrefsAlarmStorage(context: Context) : AlarmStorage {
    private val prefs = context.applicationContext
        .getSharedPreferences("kairo_alarms", Context.MODE_PRIVATE)

    override fun load(): List<AlarmEntry> {
        val raw = prefs.getString(KEY, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                AlarmEntry(
                    id = obj.optInt("id", 0),
                    hour = obj.optInt("hour", 0),
                    minute = obj.optInt("minute", 0),
                    repeatDaily = obj.optBoolean("repeat", false),
                    triggerAtMillis = obj.optLong("trigger_at", 0L)
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    override fun save(alarms: List<AlarmEntry>) {
        val array = JSONArray()
        for (alarm in alarms) {
            array.put(JSONObject().apply {
                put("id", alarm.id)
                put("hour", alarm.hour)
                put("minute", alarm.minute)
                put("repeat", alarm.repeatDaily)
                put("trigger_at", alarm.triggerAtMillis)
            })
        }
        prefs.edit().putString(KEY, array.toString()).commit()
    }

    companion object {
        private const val KEY = "alarms"
    }
}

/**
 * Real Android alarm scheduling. setAlarmClock() is used when the device
 * allows exact alarms; otherwise setAndAllowWhileIdle() is a real fallback.
 * Success is reported only after the PendingIntent is registered/removed.
 */
class AlarmManagerBackend(context: Context) : AlarmBackend {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun baseIntent(entry: AlarmEntry): Intent =
        Intent(appContext, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_FIRE
            putExtra(AlarmReceiver.EXTRA_ID, entry.id)
            putExtra(AlarmReceiver.EXTRA_HOUR, entry.hour)
            putExtra(AlarmReceiver.EXTRA_MINUTE, entry.minute)
            putExtra(AlarmReceiver.EXTRA_REPEAT, entry.repeatDaily)
        }

    private fun pendingIntent(entry: AlarmEntry, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            appContext,
            entry.id,
            baseIntent(entry),
            flags or PendingIntent.FLAG_IMMUTABLE
        )

    override fun schedule(entry: AlarmEntry, triggerAtMillis: Long): Boolean {
        return try {
            val pending = pendingIntent(entry, PendingIntent.FLAG_UPDATE_CURRENT) ?: return false
            val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                manager.canScheduleExactAlarms()
            if (exactAllowed) {
                manager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMillis, pending), pending)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            }
            pendingIntent(entry, PendingIntent.FLAG_NO_CREATE) != null
        } catch (e: Exception) {
            false
        }
    }

    override fun cancel(entry: AlarmEntry): Boolean {
        return try {
            val pending = pendingIntent(entry, PendingIntent.FLAG_NO_CREATE) ?: return true
            manager.cancel(pending)
            pending.cancel()
            pendingIntent(entry, PendingIntent.FLAG_NO_CREATE) == null
        } catch (e: Exception) {
            false
        }
    }
}
