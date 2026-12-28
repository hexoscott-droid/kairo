package com.kairo.android.control.routines

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.kairo.android.R
import com.kairo.android.control.actions.CalendarReader
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

/** Persists routines in private SharedPreferences. */
class SharedPrefsRoutineStorage(context: Context) : RoutineStorage {
    private val prefs = context.applicationContext
        .getSharedPreferences("kairo_routines", Context.MODE_PRIVATE)

    override fun load(): List<Routine> {
        val raw = prefs.getString("routines", null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                try {
                    Routine(
                        id = obj.optString("id", ""),
                        name = obj.optString("name", ""),
                        trigger = RoutineTrigger.valueOf(obj.optString("trigger", "DAILY_TIME")),
                        timeMinutes = if (obj.has("time_minutes")) obj.optInt("time_minutes") else null,
                        daysMask = obj.optInt("days_mask", Routine.ALL_DAYS),
                        packageOrApp = obj.optString("package_or_app", ""),
                        action = RoutineAction.valueOf(obj.optString("action", "REMIND")),
                        text = obj.optString("text", ""),
                        enabled = obj.optBoolean("enabled", true),
                        authorizedByUser = obj.optBoolean("authorized", true),
                        lastRunAtMs = obj.optLong("last_run_at_ms", 0L),
                        lastError = obj.optString("last_error", "")
                    )
                } catch (e: Exception) {
                    null
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    override fun save(routines: List<Routine>) {
        val array = JSONArray()
        for (r in routines) {
            array.put(JSONObject().apply {
                put("id", r.id)
                put("name", r.name)
                put("trigger", r.trigger.name)
                if (r.timeMinutes != null) put("time_minutes", r.timeMinutes)
                put("days_mask", r.daysMask)
                put("package_or_app", r.packageOrApp)
                put("action", r.action.name)
                put("text", r.text)
                put("enabled", r.enabled)
                put("authorized", r.authorizedByUser)
                put("last_run_at_ms", r.lastRunAtMs)
                put("last_error", r.lastError)
            })
        }
        prefs.edit().putString("routines", array.toString()).apply()
    }

    companion object {
        fun manager(context: Context): RoutineManager = RoutineManager(
            storage = SharedPrefsRoutineStorage(context),
            scheduler = AndroidRoutineScheduler(context)
        )
    }
}

/** Schedules daily routines with AlarmManager. Exact alarms depend on Android permission. */
class AndroidRoutineScheduler(private val context: Context) : RoutineAlarmScheduler {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    override fun schedule(routine: Routine): Boolean {
        val trigger = RoutinePolicy.nextDailyTrigger(
            routine,
            System.currentTimeMillis(),
            TimeZone.getDefault()
        ) ?: return false
        return try {
            val pending = pendingIntent(routine, trigger)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            }
            true
        } catch (e: SecurityException) {
            false
        } catch (e: Exception) {
            false
        }
    }

    override fun cancel(routine: Routine): Boolean {
        return try {
            alarmManager.cancel(pendingIntent(routine, 0L))
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun pendingIntent(routine: Routine, triggerAt: Long): PendingIntent {
        val intent = Intent(context, RoutineReceiver::class.java).apply {
            action = RoutineReceiver.ACTION_ROUTINE
            putExtra(RoutineReceiver.EXTRA_ID, routine.id)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, routine.id.hashCode(), intent, flags)
    }

    companion object {
        fun rescheduleAll(context: Context) {
            SharedPrefsRoutineStorage.manager(context).rescheduleAll()
        }
    }
}

/** Shows routine notifications and reports failure when notifications are denied. */
object RoutineNotifier {
    const val CHANNEL_ID = "kairo_routines"

    fun notify(context: Context, title: String, text: String, id: Int): Result<Unit> {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Rotinas KAIRO", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent()
        val contentIntent = PendingIntent.getActivity(
            context,
            id,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title.take(60))
            .setContentText(text.take(200))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.take(1000)))
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        return try {
            manager.notify(id, notification)
            Result.success(Unit)
        } catch (e: SecurityException) {
            Result.failure(Exception("sem permissao para mostrar notificacoes"))
        } catch (e: Exception) {
            Result.failure(Exception("nao consegui mostrar a notificacao"))
        }
    }
}

/** Executes a routine when its daily alarm fires. Never makes calls or sends messages. */
class RoutineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_ROUTINE) return
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val manager = SharedPrefsRoutineStorage.manager(context)
        val routine = manager.list().firstOrNull { it.id == id } ?: return
        val now = System.currentTimeMillis()
        if (!RoutinePolicy.shouldRunDailyAlarm(routine, now, TimeZone.getDefault())) {
            if (routine.enabled && routine.trigger == RoutineTrigger.DAILY_TIME) {
                AndroidRoutineScheduler(context).schedule(routine)
            }
            return
        }
        val error = execute(context, routine)
        manager.markRun(id, error)
        if (routine.enabled && routine.trigger == RoutineTrigger.DAILY_TIME) {
            val updated = manager.list().firstOrNull { it.id == id }
            if (updated != null) AndroidRoutineScheduler(context).schedule(updated)
        }
    }

    private fun execute(context: Context, routine: Routine): String {
        val title = "Rotina KAIRO: ${routine.name}"
        if (routine.action == RoutineAction.REPORT_AGENDA) {
            if (!CalendarReader.hasPermission(context)) {
                val message = "Nao consegui ler o calendario: falta permissao."
                RoutineNotifier.notify(context, title, message, routine.id.hashCode())
                return message
            }
            val result = CalendarReader.upcoming(context, "hoje")
            if (result.isFailure) {
                val message = "Nao consegui ler o calendario: ${result.exceptionOrNull()?.message ?: "erro"}."
                RoutineNotifier.notify(context, title, message, routine.id.hashCode())
                return message
            }
            val text = result.getOrNull().orEmpty()
            val shown = RoutineNotifier.notify(context, title, text, routine.id.hashCode())
            return if (shown.isSuccess) "" else shown.exceptionOrNull()?.message ?: "falha ao notificar"
        }
        val shown = RoutineNotifier.notify(context, title, routine.text, routine.id.hashCode())
        return if (shown.isSuccess) "" else shown.exceptionOrNull()?.message ?: "falha ao notificar"
    }

    companion object {
        const val ACTION_ROUTINE = "com.kairo.android.action.ROUTINE"
        const val EXTRA_ID = "routine_id"
    }
}

/** Called by the accessibility service when another app comes to the foreground. */
object RoutineAppTrigger {
    @Volatile
    private var lastPackage: String = ""

    fun onAppOpened(context: Context, packageName: String) {
        if (packageName.isBlank() || packageName == lastPackage) return
        lastPackage = packageName
        val manager = SharedPrefsRoutineStorage.manager(context)
        val now = System.currentTimeMillis()
        for (routine in manager.matchingAppOpened(packageName, now)) {
            val shown = RoutineNotifier.notify(
                context,
                "Rotina KAIRO: ${routine.name}",
                routine.text,
                routine.id.hashCode()
            )
            manager.markRun(
                routine.id,
                if (shown.isSuccess) "" else shown.exceptionOrNull()?.message ?: "falha ao notificar"
            )
        }
    }
}
