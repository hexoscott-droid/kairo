package com.kairo.android.control.actions

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class TimerEntry(
    val id: Int,
    val durationSeconds: Long,
    val endsAtMillis: Long
)

interface TimerStorage {
    fun load(): List<TimerEntry>
    fun save(timers: List<TimerEntry>)
}

interface TimerBackend {
    fun schedule(id: Int, endsAtMillis: Long): Boolean
    fun cancel(id: Int): Boolean
}

/** Persistent timers created by KAIRO. */
class SharedPrefsTimerStorage(context: Context) : TimerStorage {
    private val prefs = context.applicationContext
        .getSharedPreferences("kairo_timers", Context.MODE_PRIVATE)

    override fun load(): List<TimerEntry> = try {
        val array = JSONArray(prefs.getString(KEY, "[]") ?: "[]")
        (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            TimerEntry(
                id = obj.optInt("id", 0),
                durationSeconds = obj.optLong("duration", 0L),
                endsAtMillis = obj.optLong("ends_at", 0L)
            )
        }
    } catch (e: Exception) {
        emptyList()
    }

    override fun save(timers: List<TimerEntry>) {
        val array = JSONArray()
        for (timer in timers) {
            array.put(JSONObject().apply {
                put("id", timer.id)
                put("duration", timer.durationSeconds)
                put("ends_at", timer.endsAtMillis)
            })
        }
        prefs.edit().putString(KEY, array.toString()).commit()
    }

    companion object {
        private const val KEY = "timers"
    }
}

/** AlarmManager-backed timer alarm (works when the app is in the background). */
class AlarmTimerBackend(context: Context) : TimerBackend {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun intent(id: Int): Intent =
        Intent(appContext, TimerReceiver::class.java).apply {
            action = TimerReceiver.ACTION_TIMER
            putExtra(TimerReceiver.EXTRA_ID, id)
        }

    private fun pending(id: Int, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            appContext,
            TIMER_REQUEST_BASE + id,
            intent(id),
            flags or PendingIntent.FLAG_IMMUTABLE
        )

    override fun schedule(id: Int, endsAtMillis: Long): Boolean {
        return try {
            val pending = pending(id, PendingIntent.FLAG_UPDATE_CURRENT) ?: return false
            val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                manager.canScheduleExactAlarms()
            if (exactAllowed) {
                manager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    endsAtMillis,
                    pending
                )
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAtMillis, pending)
            }
            pending(id, PendingIntent.FLAG_NO_CREATE) != null
        } catch (e: Exception) {
            false
        }
    }

    override fun cancel(id: Int): Boolean {
        return try {
            val pending = pending(id, PendingIntent.FLAG_NO_CREATE) ?: return true
            manager.cancel(pending)
            pending.cancel()
            pending(id, PendingIntent.FLAG_NO_CREATE) == null
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        private const val TIMER_REQUEST_BASE = 50_000
    }
}

class TimerOperations(
    private val storage: TimerStorage,
    private val backend: TimerBackend,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val timeZone: () -> TimeZone = { TimeZone.getDefault() }
) {
    fun create(durationSeconds: Long): Result<String> {
        if (durationSeconds <= 0L || durationSeconds > MAX_SECONDS) {
            return Result.failure(Exception("duracao invalida"))
        }
        val now = clock()
        val existing = storage.load()
        val nextId = (existing.maxOfOrNull { it.id } ?: 0) + 1
        val endsAt = now + durationSeconds * 1000L
        val entry = TimerEntry(nextId, durationSeconds, endsAt)
        if (!backend.schedule(nextId, endsAt)) {
            return Result.failure(Exception("o Android nao confirmou a criacao do temporizador"))
        }
        storage.save(existing.filter { it.endsAtMillis > now } + entry)
        return Result.success(
            "Temporizador de ${describeDuration(durationSeconds)} definido. " +
                "Termina as ${formatClock(endsAt)}. ${AlarmTime.describeRemaining(endsAt, now)}"
        )
    }

    fun list(): Result<String> {
        val now = clock()
        val timers = storage.load().filter { it.endsAtMillis > now }
        if (timers.isEmpty()) return Result.success("Nao ha temporizadores ativos.")
        val parts = timers.sortedBy { it.endsAtMillis }.map { timer ->
            "${describeDuration(timer.durationSeconds)} (termina as ${formatClock(timer.endsAtMillis)}): " +
                AlarmTime.describeRemaining(timer.endsAtMillis, now)
        }
        return Result.success("Temporizadores ativos: ${parts.joinToString("; ")}.")
    }

    fun cancel(target: String): Result<String> {
        val now = clock()
        val all = storage.load()
        val active = all.filter { it.endsAtMillis > now }
        if (active.isEmpty()) return Result.failure(Exception("nao ha temporizadores ativos"))
        val norm = target.trim().lowercase(Locale.ROOT)
        val selected: List<TimerEntry> = when (norm) {
            "", "proximo", "todos", "tudo" -> if (norm == "todos" || norm == "tudo") {
                active
            } else {
                listOf(active.minByOrNull { it.endsAtMillis }!!)
            }
            else -> {
                val id = norm.removePrefix("temporizador ").trim().toIntOrNull()
                listOfNotNull(active.firstOrNull { it.id == id })
            }
        }
        if (selected.isEmpty()) return Result.failure(Exception("nao encontrei o temporizador pedido"))
        val cancelled = selected.filter { backend.cancel(it.id) }
        if (cancelled.isEmpty()) {
            return Result.failure(Exception("o Android nao confirmou o cancelamento do temporizador"))
        }
        storage.save(all.filterNot { entry -> cancelled.any { it.id == entry.id } })
        return Result.success(
            if (cancelled.size == 1) "Temporizador cancelado."
            else "Temporizadores cancelados: ${cancelled.size}."
        )
    }

    private fun describeDuration(totalSeconds: Long): String {
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        val parts = ArrayList<String>()
        if (hours > 0) parts.add("$hours h")
        if (minutes > 0) parts.add("$minutes min")
        if (seconds > 0 || parts.isEmpty()) parts.add("$seconds s")
        return parts.joinToString(" ")
    }

    private fun formatClock(millis: Long): String {
        val format = SimpleDateFormat("HH:mm", Locale.ROOT)
        format.timeZone = timeZone()
        return format.format(Date(millis))
    }

    companion object {
        private const val MAX_SECONDS = 24L * 60L * 60L
    }
}

/** Shows the timer notification when the real Android timer fires. */
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_TIMER) return
        val id = intent.getIntExtra(EXTRA_ID, -1)
        if (id < 0) return
        val storage = SharedPrefsTimerStorage(context)
        storage.save(storage.load().filterNot { it.id == id })
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Temporizadores KAIRO",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setSound(sound, null)
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent()
        val contentIntent = PendingIntent.getActivity(
            context,
            id,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Temporizador KAIRO")
            .setContentText("O tempo terminou.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setSound(sound)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        try {
            manager.notify(20_000 + id, notification)
        } catch (e: SecurityException) {
            // Notification permission missing: the timer still fired.
        }
    }

    companion object {
        const val ACTION_TIMER = "com.kairo.android.action.TIMER"
        const val EXTRA_ID = "timer_id"
        private const val CHANNEL_ID = "kairo_timer"
    }
}
