package dev.sade.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class CalendarWidgetModelTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private fun event(id: String, day: LocalDate, hour: Int = 13, weekly: Boolean = false, eventZone: ZoneId = zone) =
        CalendarEvent(id = id, title = id, startEpochMillis = day.atTime(hour, 0).atZone(eventZone).toInstant().toEpochMilli(),
            repeatWeekly = weekly, repeatZoneId = eventZone.id)

    @Test fun decemberMatchesMondayFirstReferenceIncludingAdjacentMonths() {
        val days = CalendarWidgetModel.month(YearMonth.of(2026, 12), emptyList(), zone)
        assertEquals(35, days.size)
        assertEquals(LocalDate.of(2026, 11, 30), days.first().date)
        assertEquals(LocalDate.of(2027, 1, 3), days.last().date)
    }

    @Test fun fourAndSixWeekMonthsHaveExactlyTheRequiredCompleteWeeks() {
        assertEquals(28, CalendarWidgetModel.month(YearMonth.of(2027, 2), emptyList(), zone).size)
        assertEquals(42, CalendarWidgetModel.month(YearMonth.of(2026, 8), emptyList(), zone).size)
    }

    @Test fun compactWeekNeverLeaksIntoAnotherWeekAcrossYearBoundary() {
        val first = LocalDate.of(2026, 12, 28)
        val monday = event("monday", first)
        val sunday = event("sunday", first.plusDays(6))
        val next = event("next", first.plusDays(7), 0)
        val days = CalendarWidgetModel.week(LocalDate.of(2027, 1, 1), listOf(next, sunday, monday), zone)
        assertEquals((0L..6L).map(first::plusDays), days.map { it.date })
        assertEquals(listOf(monday, sunday), days.flatMap { it.occurrences }.map { it.event })
    }

    @Test fun leapDayAppearsExactlyOnce() {
        assertEquals(1, CalendarWidgetModel.month(YearMonth.of(2028, 2), emptyList(), zone)
            .count { it.date == LocalDate.of(2028, 2, 29) })
    }

    @Test fun groupsUseDisplayTimezoneAndStableChronologicalOrdering() {
        val day = LocalDate.of(2026, 12, 5)
        val morning = event("morning", day, 8)
        val evening = event("evening", day, 18)
        val utcLate = event("late", day, 23, eventZone = ZoneId.of("UTC"))
        val days = CalendarWidgetModel.month(YearMonth.of(2026, 12), listOf(evening, utcLate, morning, morning), zone)
        assertEquals(listOf(morning, evening), days.single { it.date == day }.occurrences.map { it.event })
        assertEquals(utcLate, days.single { it.date == day.plusDays(1) }.occurrences.single().event)
    }

    @Test fun weeklyInstancesRetainTheirRealLocalTimeAcrossDst() {
        val berlin = ZoneId.of("Europe/Berlin")
        val anchor = event("weekly", LocalDate.of(2026, 3, 8), 9, true, berlin)
        val days = CalendarWidgetModel.month(YearMonth.of(2026, 3), listOf(anchor), berlin)
        val occurrences = days.flatMap { it.occurrences }
        assertEquals(listOf(8, 15, 22, 29).map { LocalDate.of(2026, 3, it) } + LocalDate.of(2026, 4, 5),
            occurrences.map { java.time.Instant.ofEpochMilli(it.startEpochMillis).atZone(berlin).toLocalDate() })
        assertTrue(occurrences.all { java.time.Instant.ofEpochMilli(it.startEpochMillis).atZone(berlin).hour == 9 })
        assertTrue(occurrences.all { it.event == anchor })
    }
}
