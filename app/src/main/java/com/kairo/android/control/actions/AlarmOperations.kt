package com.kairo.android.control.actions

import java.util.Locale
import java.util.TimeZone

data class AlarmEntry(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val repeatDaily: Boolean = false
) {
    val timeText: String get() = AlarmTime.format(hour, minute)
}

interface AlarmStorage {
    fun load(): List<AlarmEntry>
    fun save(alarms: List<AlarmEntry>)
}

/**
 * Gateway to the real Android alarm service. Every method returns true only
 * when the alarm service confirmed the change.
 */
interface AlarmBackend {
    fun schedule(entry: AlarmEntry, triggerAtMillis: Long): Boolean
    fun cancel(entry: AlarmEntry): Boolean
}

/**
 * Alarm use cases: create, list, cancel, repeat and remaining time.
 * Pure logic; Android storage and AlarmManager are injected.
 */
class AlarmOperations(
    private val storage: AlarmStorage,
    private val backend: AlarmBackend,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val timeZone: () -> TimeZone = { TimeZone.getDefault() }
) {
    fun create(hour: Int, minute: Int, repeatDaily: Boolean = false): Result<String> {
        if (hour !in 0..23 || minute !in 0..59) {
            return Result.failure(Exception("hora invalida"))
        }
        val existing = storage.load()
        val nextId = (existing.maxOfOrNull { it.id } ?: 0) + 1
        val entry = AlarmEntry(nextId, hour, minute, repeatDaily)
        val now = clock()
        val triggerAt = AlarmTime.nextTriggerMillis(hour, minute, now, timeZone())
        if (!backend.schedule(entry, triggerAt)) {
            return Result.failure(Exception("o Android nao confirmou a criacao do alarme"))
        }
        // Replace a previous alarm at the same time so it is not duplicated.
        val remaining = existing.filterNot { it.hour == hour && it.minute == minute }
        storage.save(remaining + entry)
        val repeatText = if (repeatDaily) " Vai repetir todos os dias." else ""
        return Result.success(
            "Alarme criado para as ${entry.timeText}.$repeatText " +
                AlarmTime.describeRemaining(triggerAt, now)
        )
    }

    fun list(): Result<String> {
        val alarms = storage.load()
        if (alarms.isEmpty()) {
            return Result.success("Nao ha alarmes criados pelo KAIRO neste dispositivo.")
        }
        val now = clock()
        val zone = timeZone()
        val parts = alarms
            .map { entry ->
                entry to AlarmTime.nextTriggerMillis(entry.hour, entry.minute, now, zone)
            }
            .sortedBy { it.second }
            .map { (entry, trigger) ->
                val repeat = if (entry.repeatDaily) ", todos os dias" else ""
                "${entry.timeText}$repeat: ${AlarmTime.describeRemaining(trigger, now)}"
            }
        return Result.success("Alarmes criados pelo KAIRO: ${parts.joinToString("; ")}.")
    }

    fun remaining(target: String): Result<String> {
        val alarms = storage.load()
        if (alarms.isEmpty()) {
            return Result.failure(Exception("nao ha alarmes criados pelo KAIRO"))
        }
        val entry = resolveEntry(alarms, target)
            ?: return Result.failure(Exception("nao encontrei o alarme pedido"))
        val now = clock()
        val trigger = AlarmTime.nextTriggerMillis(entry.hour, entry.minute, now, timeZone())
        return Result.success(
            "Para as ${entry.timeText}: ${AlarmTime.describeRemaining(trigger, now)}"
        )
    }

    fun cancel(target: String): Result<String> {
        val alarms = storage.load()
        if (alarms.isEmpty()) {
            return Result.failure(Exception("nao ha alarmes criados pelo KAIRO"))
        }
        val norm = target.trim().lowercase(Locale.ROOT)
        val selected: List<AlarmEntry> = if (norm == "todos" || norm == "tudo") {
            alarms
        } else {
            listOfNotNull(resolveEntry(alarms, target))
        }
        if (selected.isEmpty()) {
            return Result.failure(Exception("nao encontrei o alarme pedido"))
        }
        val cancelled = selected.filter { backend.cancel(it) }
        if (cancelled.isEmpty()) {
            return Result.failure(Exception("o Android nao confirmou o cancelamento do alarme"))
        }
        storage.save(alarms.filterNot { entry -> cancelled.any { it.id == entry.id } })
        val times = cancelled.joinToString(", ") { it.timeText }
        val partial = if (cancelled.size < selected.size) {
            " Nao consegui confirmar todos os alarmes."
        } else {
            ""
        }
        val text = if (cancelled.size == 1) {
            "Alarme das $times cancelado."
        } else {
            "Alarmes cancelados: $times."
        }
        return Result.success(text + partial)
    }

    fun repeat(target: String): Result<String> {
        val alarms = storage.load()
        if (alarms.isEmpty()) {
            return Result.failure(Exception("nao ha alarmes criados pelo KAIRO"))
        }
        val entry = resolveEntry(alarms, target)
            ?: return Result.failure(Exception("nao encontrei o alarme pedido"))
        val updated = entry.copy(repeatDaily = true)
        val now = clock()
        val trigger = AlarmTime.nextTriggerMillis(updated.hour, updated.minute, now, timeZone())
        if (!backend.schedule(updated, trigger)) {
            return Result.failure(Exception("o Android nao confirmou a repeticao do alarme"))
        }
        storage.save(alarms.map { if (it.id == entry.id) updated else it })
        return Result.success(
            "Alarme das ${updated.timeText} vai repetir todos os dias. " +
                AlarmTime.describeRemaining(trigger, now)
        )
    }

    private fun resolveEntry(alarms: List<AlarmEntry>, target: String): AlarmEntry? {
        val norm = target.trim().lowercase(Locale.ROOT)
        if (norm.isEmpty() || norm == "proximo" || norm == "next" || norm == "proximo alarme") {
            val now = clock()
            val zone = timeZone()
            return alarms.minByOrNull {
                AlarmTime.nextTriggerMillis(it.hour, it.minute, now, zone)
            }
        }
        val parsed = AlarmTime.parse(norm) ?: return null
        return alarms.firstOrNull { it.hour == parsed.first && it.minute == parsed.second }
    }
}
