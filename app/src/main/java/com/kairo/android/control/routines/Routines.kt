package com.kairo.android.control.routines

import com.kairo.android.control.ActionPolicy
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

enum class RoutineTrigger { DAILY_TIME, APP_OPENED }

/** Only safe routine actions exist. Calls, messages and payments are never routines. */
enum class RoutineAction { REMIND, REPORT_AGENDA }

data class Routine(
    val id: String = "routine-" + UUID.randomUUID().toString().take(8),
    val name: String,
    val trigger: RoutineTrigger,
    /** Minutes after midnight for DAILY_TIME. */
    val timeMinutes: Int? = null,
    /** Bit 0 = Monday ... bit 6 = Sunday. */
    val daysMask: Int = ALL_DAYS,
    val packageOrApp: String = "",
    val action: RoutineAction = RoutineAction.REMIND,
    val text: String = "",
    val enabled: Boolean = true,
    val authorizedByUser: Boolean = true,
    val lastRunAtMs: Long = 0L,
    val lastError: String = ""
) {
    val timeText: String get() = timeMinutes?.let { RoutinePolicy.formatTime(it) } ?: ""

    companion object {
        const val ALL_DAYS = 0b1111111
        const val WEEKDAYS = 0b0011111
        const val WEEKEND = 0b1100000
    }
}

object RoutinePolicy {
    private val APP_PACKAGES = mapOf(
        "whatsapp" to "com.whatsapp",
        "zap" to "com.whatsapp",
        "instagram" to "com.instagram.android",
        "facebook" to "com.facebook.katana",
        "youtube" to "com.google.android.youtube",
        "chrome" to "com.android.chrome",
        "gmail" to "com.google.android.gm",
        "telefone" to "com.samsung.android.dialer",
        "mensagens" to "com.samsung.android.messaging",
        "definicoes" to "com.android.settings",
        "spotify" to "com.spotify.music"
    )

    fun validate(routine: Routine): String? {
        if (routine.name.trim().isEmpty() || routine.name.length > 80) {
            return "nome da rotina invalido"
        }
        if (!routine.authorizedByUser) return "rotina sem autorizacao do utilizador"
        if (routine.trigger == RoutineTrigger.DAILY_TIME) {
            val minutes = routine.timeMinutes ?: return "hora da rotina em falta"
            if (minutes !in 0..1439) return "hora da rotina invalida"
            if (routine.daysMask and 0b1111111 == 0) return "escolha pelo menos um dia"
        }
        if (routine.trigger == RoutineTrigger.APP_OPENED) {
            if (routine.packageOrApp.trim().isEmpty()) return "aplicacao da rotina em falta"
            if (routine.packageOrApp.length > 120) return "aplicacao da rotina invalida"
        }
        if (routine.action == RoutineAction.REMIND &&
            (routine.text.trim().isEmpty() || routine.text.length > 300)
        ) {
            return "texto do lembrete em falta ou demasiado longo"
        }
        return null
    }

    fun parseTime(text: String): Int? {
        val parsed = ActionPolicy.parseAlarmTime(text) ?: return null
        return parsed.first * 60 + parsed.second
    }

    fun formatTime(minutes: Int): String {
        val safe = minutes.coerceIn(0, 1439)
        return String.format(Locale.ROOT, "%02d:%02d", safe / 60, safe % 60)
    }

    /** Bit index for a Calendar day constant: Monday=0 ... Sunday=6. */
    fun dayBit(calendarDay: Int): Int = when (calendarDay) {
        Calendar.MONDAY -> 0
        Calendar.TUESDAY -> 1
        Calendar.WEDNESDAY -> 2
        Calendar.THURSDAY -> 3
        Calendar.FRIDAY -> 4
        Calendar.SATURDAY -> 5
        Calendar.SUNDAY -> 6
        else -> 0
    }

    fun nextDailyTrigger(routine: Routine, nowMs: Long, zone: TimeZone): Long? {
        if (routine.trigger != RoutineTrigger.DAILY_TIME || !routine.enabled) return null
        val minutes = routine.timeMinutes ?: return null
        if (minutes !in 0..1439) return null
        for (offset in 0..7) {
            val candidate = Calendar.getInstance(zone).apply {
                timeInMillis = nowMs
                add(Calendar.DAY_OF_YEAR, offset)
                set(Calendar.HOUR_OF_DAY, minutes / 60)
                set(Calendar.MINUTE, minutes % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (candidate.timeInMillis <= nowMs) continue
            val bit = dayBit(candidate.get(Calendar.DAY_OF_WEEK))
            if (routine.daysMask and (1 shl bit) != 0) {
                return candidate.timeInMillis
            }
        }
        return null
    }

    fun matchesApp(routine: Routine, packageName: String): Boolean {
        if (routine.trigger != RoutineTrigger.APP_OPENED || !routine.enabled) return false
        val wanted = ActionPolicy.normalize(routine.packageOrApp)
        val pkg = packageName.trim().lowercase(Locale.ROOT)
        if (wanted.isEmpty() || pkg.isEmpty()) return false
        if (pkg == wanted) return true
        val mapped = APP_PACKAGES[wanted]
        if (mapped != null && mapped == pkg) return true
        val label = APP_PACKAGES.entries.firstOrNull { it.value == pkg }?.key ?: return false
        return label == wanted
    }

    fun shouldRunOnAppOpen(routine: Routine, nowMs: Long): Boolean {
        if (!matchesApp(routine, routine.packageOrApp)) return false
        if (routine.lastRunAtMs > 0L && nowMs - routine.lastRunAtMs < APP_OPEN_THROTTLE_MS) {
            return false
        }
        return true
    }

    fun shouldRunDailyAlarm(routine: Routine, nowMs: Long, zone: TimeZone): Boolean {
        if (routine.trigger != RoutineTrigger.DAILY_TIME || !routine.enabled) return false
        val calendar = Calendar.getInstance(zone).apply { timeInMillis = nowMs }
        val bit = dayBit(calendar.get(Calendar.DAY_OF_WEEK))
        if (routine.daysMask and (1 shl bit) == 0) return false
        val minutes = routine.timeMinutes ?: return false
        val nowMinutes = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        if (nowMinutes < minutes) return false
        // Do not run twice in the same day.
        if (routine.lastRunAtMs > 0L) {
            val last = Calendar.getInstance(zone).apply { timeInMillis = routine.lastRunAtMs }
            if (last.get(Calendar.YEAR) == calendar.get(Calendar.YEAR) &&
                last.get(Calendar.DAY_OF_YEAR) == calendar.get(Calendar.DAY_OF_YEAR)
            ) {
                return false
            }
        }
        return true
    }

    fun describeDays(mask: Int): String {
        if (mask and 0b1111111 == 0b1111111) return "todos os dias"
        if (mask == Routine.WEEKDAYS) return "dias uteis"
        val names = listOf("seg", "ter", "qua", "qui", "sex", "sab", "dom")
        val picked = names.filterIndexed { index, _ -> mask and (1 shl index) != 0 }
        return if (picked.isEmpty()) "nenhum dia" else picked.joinToString(", ")
    }

    const val APP_OPEN_THROTTLE_MS = 60_000L
}

interface RoutineStorage {
    fun load(): List<Routine>
    fun save(routines: List<Routine>)
}

interface RoutineAlarmScheduler {
    fun schedule(routine: Routine): Boolean
    fun cancel(routine: Routine): Boolean
}

/** Adds validation, enable/disable/remove and scheduling on top of storage. */
class RoutineManager(
    private val storage: RoutineStorage,
    private val scheduler: RoutineAlarmScheduler,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: () -> TimeZone = { TimeZone.getDefault() }
) {
    fun list(): List<Routine> = storage.load()

    fun add(routine: Routine): Result<Routine> {
        val problem = RoutinePolicy.validate(routine)
        if (problem != null) return Result.failure(Exception(problem))
        val current = storage.load()
        if (current.size >= MAX_ROUTINES) {
            return Result.failure(Exception("limite de rotinas atingido"))
        }
        val saved = routine.copy(name = routine.name.trim(), text = routine.text.trim())
        val updated = current.filterNot { it.id == saved.id } + saved
        if (saved.enabled && saved.trigger == RoutineTrigger.DAILY_TIME) {
            if (!scheduler.schedule(saved)) {
                return Result.failure(Exception("o Android nao confirmou o agendamento da rotina"))
            }
        }
        storage.save(updated)
        return Result.success(saved)
    }

    fun setEnabled(id: String, enabled: Boolean): Result<Routine> {
        val current = storage.load()
        val routine = current.firstOrNull { it.id == id }
            ?: return Result.failure(Exception("rotina nao encontrada"))
        val updated = routine.copy(enabled = enabled)
        if (updated.trigger == RoutineTrigger.DAILY_TIME) {
            if (enabled) {
                if (!scheduler.schedule(updated)) {
                    return Result.failure(Exception("o Android nao confirmou o agendamento da rotina"))
                }
            } else {
                scheduler.cancel(routine)
            }
        }
        storage.save(current.map { if (it.id == id) updated else it })
        return Result.success(updated)
    }

    fun remove(id: String): Boolean {
        val current = storage.load()
        val routine = current.firstOrNull { it.id == id } ?: return false
        scheduler.cancel(routine)
        storage.save(current.filterNot { it.id == id })
        return true
    }

    fun markRun(id: String, error: String = ""): Routine? {
        val current = storage.load()
        val routine = current.firstOrNull { it.id == id } ?: return null
        val updated = routine.copy(lastRunAtMs = clock(), lastError = error)
        storage.save(current.map { if (it.id == id) updated else it })
        return updated
    }

    /** Daily routines whose alarm is due now. */
    fun dueDaily(nowMs: Long = clock()): List<Routine> = storage.load().filter {
        RoutinePolicy.shouldRunDailyAlarm(it, nowMs, zone())
    }

    /** App-opened routines matching the package. */
    fun matchingAppOpened(packageName: String, nowMs: Long = clock()): List<Routine> =
        storage.load().filter {
            RoutinePolicy.matchesApp(it, packageName) &&
                (it.lastRunAtMs == 0L || nowMs - it.lastRunAtMs >= RoutinePolicy.APP_OPEN_THROTTLE_MS)
        }

    fun rescheduleAll(): Int {
        var count = 0
        for (routine in storage.load()) {
            if (routine.enabled && routine.trigger == RoutineTrigger.DAILY_TIME) {
                if (scheduler.schedule(routine)) count++
            }
        }
        return count
    }

    companion object {
        const val MAX_ROUTINES = 20
    }
}
