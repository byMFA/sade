package dev.sade.core

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Calendar widgets use Monday-first dates; the existing in-app board is unchanged. */
object CalendarWidgetModel {
    fun month(month: YearMonth, events: List<CalendarEvent>, zone: ZoneId): List<MonthBoardDay> {
        val first = month.atDay(1).minusDays((month.atDay(1).dayOfWeek.value - 1).toLong())
        val count = ((month.atDay(1).dayOfWeek.value - 1 + month.lengthOfMonth() + 6) / 7) * 7
        return days(first, count, events, zone)
    }

    fun week(day: LocalDate, events: List<CalendarEvent>, zone: ZoneId): List<MonthBoardDay> =
        days(day.minusDays((day.dayOfWeek.value - 1).toLong()), 7, events, zone)

    private fun days(first: LocalDate, count: Int, events: List<CalendarEvent>, zone: ZoneId): List<MonthBoardDay> {
        val from = first.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = first.plusDays(count.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        val grouped = events.distinctBy { it.id }.flatMap { WeeklyRecurrence.occurrencesBetween(it, from, until) }
            .sortedWith(compareBy<EventOccurrence> { it.startEpochMillis }.thenBy { it.event.id })
            .groupBy { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() }
        return List(count) { index -> first.plusDays(index.toLong()).let { MonthBoardDay(it, grouped[it].orEmpty()) } }
    }
}
