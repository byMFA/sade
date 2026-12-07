package dev.sade.app.google

import dev.sade.core.CalendarEvent
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Calendar Provider has already expanded recurrences and their exceptions for these rows. */
internal data class GoogleCalendarRow(
    val accountName: String,
    val calendarKey: String,
    val eventKey: String,
    val providerEventId: Long,
    val title: String,
    val beginEpochMillis: Long,
    val endEpochMillis: Long,
    val allDay: Boolean,
    val weekly: Boolean,
    val note: String = "",
)

internal object GoogleCalendarMapping {
    const val PREFIX = "gcal:"
    private const val MAX_EPOCH = 32_503_680_000_000L

    /** All-day UTC dates describe calendar dates, not a midnight appointment in UTC. */
    fun map(row: GoogleCalendarRow, from: LocalDate, until: LocalDate, zone: ZoneId): List<CalendarEvent> {
        if (row.beginEpochMillis !in 0..MAX_EPOCH || row.endEpochMillis <= row.beginEpochMillis ||
            row.endEpochMillis > MAX_EPOCH || from >= until) return emptyList()
        val title = limited(row.title.trim().ifBlank { "Google Takvim etkinliği" }, 300)
        val note = limited(row.note, 10_000)
        if (!row.allDay) {
            val minutes = ((row.endEpochMillis - row.beginEpochMillis + 59_999L) / 60_000L)
            if (minutes !in 1..Int.MAX_VALUE.toLong()) return emptyList()
            return listOf(CalendarEvent(
                id = stableId(row, "time:${row.beginEpochMillis}"), title = title,
                startEpochMillis = row.beginEpochMillis, durationMinutes = minutes.toInt(), note = note,
                repeatWeekly = false, allDay = false, sourceWeekly = row.weekly,
            ))
        }
        val first = Instant.ofEpochMilli(row.beginEpochMillis).atZone(ZoneOffset.UTC).toLocalDate()
        val exclusive = Instant.ofEpochMilli(row.endEpochMillis).atZone(ZoneOffset.UTC).toLocalDate()
            .takeIf { it > first } ?: first.plusDays(1)
        var day = maxOf(first, from)
        val last = minOf(exclusive, until)
        return buildList {
            while (day < last) {
                val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
                val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val minutes = ((end - start) / 60_000L).toInt()
                // A civil date can be skipped by a historical time-zone change.
                if (minutes > 0) add(CalendarEvent(
                    id = stableId(row, "date:$day"), title = title, startEpochMillis = start,
                    durationMinutes = minutes, note = note, repeatWeekly = false,
                    allDay = true, sourceWeekly = row.weekly,
                ))
                day = day.plusDays(1)
            }
        }
    }

    private fun stableId(row: GoogleCalendarRow, instance: String): String {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            listOf(row.accountName, row.calendarKey, row.eventKey, instance).forEach { value ->
                val encoded = value.toByteArray(Charsets.UTF_8)
                out.writeInt(encoded.size)
                out.write(encoded)
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray())
        val hex = CharArray(digest.size * 2)
        val alphabet = "0123456789abcdef"
        digest.forEachIndexed { index, byte ->
            val value = byte.toInt() and 255
            hex[index * 2] = alphabet[value ushr 4]
            hex[index * 2 + 1] = alphabet[value and 15]
        }
        return PREFIX + String(hex)
    }

    private fun limited(value: String, maximum: Int): String {
        if (value.length <= maximum) return value
        val end = if (value[maximum - 1].isHighSurrogate() && value[maximum].isLowSurrogate()) maximum - 1 else maximum
        return value.take(end)
    }
}
