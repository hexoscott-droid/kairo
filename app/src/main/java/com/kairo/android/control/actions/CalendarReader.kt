package com.kairo.android.control.actions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Reads real calendar events with READ_CALENDAR. All-day events are included
 * as "todo o dia". No event is invented; missing permission is reported.
 */
object CalendarReader {
    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun upcoming(context: Context, range: String, nowMs: Long = System.currentTimeMillis()): Result<String> {
        if (!hasPermission(context)) {
            return Result.failure(Exception("preciso de permissao para ler o calendario"))
        }
        val now = Calendar.getInstance().apply { timeInMillis = nowMs }
        val end = Calendar.getInstance().apply {
            timeInMillis = nowMs
            when (range.lowercase(Locale.ROOT)) {
                "hoje" -> {
                    set(Calendar.HOUR_OF_DAY, 23)
                    set(Calendar.MINUTE, 59)
                    set(Calendar.SECOND, 59)
                }
                "semana" -> add(Calendar.DAY_OF_YEAR, 7)
                else -> add(Calendar.DAY_OF_YEAR, 14)
            }
        }
        return try {
            val projection = arrayOf(
                CalendarContract.Events.TITLE,
                CalendarContract.Events.DTSTART,
                CalendarContract.Events.ALL_DAY
            )
            val selection = "${CalendarContract.Events.DTSTART} >= ? AND " +
                "${CalendarContract.Events.DTSTART} <= ? AND " +
                "${CalendarContract.Events.DELETED} = 0"
            val args = arrayOf(nowMs.toString(), end.timeInMillis.toString())
            val parts = ArrayList<String>()
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                selection,
                args,
                "${CalendarContract.Events.DTSTART} ASC"
            )?.use { cursor ->
                val titleIndex = cursor.getColumnIndex(CalendarContract.Events.TITLE)
                val startIndex = cursor.getColumnIndex(CalendarContract.Events.DTSTART)
                val allDayIndex = cursor.getColumnIndex(CalendarContract.Events.ALL_DAY)
                while (cursor.moveToNext() && parts.size < MAX_EVENTS) {
                    val title = cursor.getString(titleIndex)?.trim().orEmpty().ifBlank { "Compromisso" }
                    val start = cursor.getLong(startIndex)
                    val allDay = allDayIndex >= 0 && cursor.getInt(allDayIndex) == 1
                    val whenText = if (allDay) {
                        "todo o dia"
                    } else {
                        SimpleDateFormat("dd/MM 'as' HH:mm", Locale.ROOT).format(Date(start))
                    }
                    parts.add("$title ($whenText)")
                }
            }
            if (parts.isEmpty()) {
                Result.success("Nao ha compromissos no calendario para esse periodo.")
            } else {
                Result.success("Compromissos: ${parts.joinToString("; ")}.")
            }
        } catch (e: SecurityException) {
            Result.failure(Exception("permissao de calendario em falta"))
        } catch (e: Exception) {
            Result.failure(Exception("nao consegui ler o calendario"))
        }
    }

    private const val MAX_EVENTS = 6
}
