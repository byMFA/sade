package dev.sade.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Spoken calendar text; routines and acknowledgment state are deliberately not inputs. */
object TodayAgendaSpeech {
    fun occurrences(events: List<CalendarEvent>, day: LocalDate, zone: ZoneId): List<EventOccurrence> {
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return events.distinctBy { it.id }.flatMap { WeeklyRecurrence.occurrencesBetween(it, from, until) }
            .sortedWith(compareBy<EventOccurrence> { it.startEpochMillis }.thenBy { it.event.id })
    }

    fun sentences(events: List<CalendarEvent>, day: LocalDate, zone: ZoneId): List<String> {
        val occurrences = occurrences(events, day, zone)
        if (occurrences.isEmpty()) return listOf("Bugün takviminde plan yok.")
        return listOf("Bugün takviminde ${occurrences.size} plan var.") + occurrences.map {
            val time = Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalTime()
            val clock = number(time.hour) + if (time.minute == 0) "" else " " + number(time.minute)
            if (it.event.allDay) "Tüm gün. ${it.event.title.trim()}." else "Saat $clock. ${it.event.title.trim()}."
        }
    }

    /** Respect the engine's UTF-16 limit without cutting a surrogate pair in half. */
    fun chunks(sentences: List<String>, maxLength: Int): List<String> {
        require(maxLength >= 2)
        return buildList {
            sentences.forEach { sentence ->
                var rest = sentence.trim()
                while (rest.length > maxLength) {
                    var end = maxLength
                    if (Character.isHighSurrogate(rest[end - 1]) && Character.isLowSurrogate(rest[end])) end--
                    val space = rest.lastIndexOf(' ', end - 1)
                    if (space > 0) end = space
                    add(rest.substring(0, end).trim())
                    rest = rest.substring(end).trimStart()
                }
                if (rest.isNotBlank()) add(rest)
            }
        }
    }

    private fun number(value: Int): String {
        val units = listOf("sıfır", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz")
        val tens = listOf("", "on", "yirmi", "otuz", "kırk", "elli")
        return if (value < 10) units[value] else tens[value / 10] + if (value % 10 == 0) "" else " " + units[value % 10]
    }
}
