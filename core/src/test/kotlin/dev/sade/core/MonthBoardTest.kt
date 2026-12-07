package dev.sade.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class MonthBoardTest {
    private val istanbul = ZoneId.of("Europe/Istanbul")
    private fun event(date: LocalDate, hour: Int = 13, weekly: Boolean = false, zone: ZoneId = istanbul) =
        CalendarEvent(title = "Plan", startEpochMillis = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli(),
            repeatWeekly = weekly, repeatZoneId = zone.id)

    @Test fun januaryIncludesPreviousYearAndOnlyCompleteWeeks() {
        val days = MonthBoard.days(YearMonth.of(2027, 1), emptyList(), istanbul)
        assertEquals(LocalDate.of(2026, 12, 27), days.first().date)
        assertEquals(LocalDate.of(2027, 2, 6), days.last().date)
        assertEquals(42, days.size)
    }

    @Test fun sundayMonthStartDoesNotAddAnExtraWeek() {
        val days = MonthBoard.days(YearMonth.of(2026, 2), emptyList(), istanbul)
        assertEquals(28, days.size)
        assertEquals(LocalDate.of(2026, 2, 1), days.first().date)
        assertEquals(LocalDate.of(2026, 2, 28), days.last().date)
    }

    @Test fun leapDayIsPresentOnce() {
        val days = MonthBoard.days(YearMonth.of(2028, 2), emptyList(), istanbul)
        assertEquals(1, days.count { it.date == LocalDate.of(2028, 2, 29) })
    }

    @Test fun recordsAreSortedAndGroupedByDisplayTimezone() {
        val early = event(LocalDate.of(2026, 12, 5), 8)
        val late = event(LocalDate.of(2026, 12, 5), 18)
        val midnightUtc = event(LocalDate.of(2026, 12, 5), 23, zone = ZoneId.of("UTC"))
        val days = MonthBoard.days(YearMonth.of(2026, 12), listOf(late, midnightUtc, early), istanbul)
        assertEquals(listOf(early, late), days.single { it.date.dayOfMonth == 5 }.occurrences.map { it.event })
        assertEquals(listOf(midnightUtc), days.single { it.date.dayOfMonth == 6 }.occurrences.map { it.event })
    }

    @Test fun weeklyInstancesKeepLocalDateAcrossDstAndKeepOriginalEvent() {
        val berlin = ZoneId.of("Europe/Berlin")
        val anchor = event(LocalDate.of(2026, 3, 8), 9, weekly = true, zone = berlin)
        val occurrences = MonthBoard.days(YearMonth.of(2026, 3), listOf(anchor), berlin)
            .flatMap { it.occurrences }
        assertEquals(listOf(8, 15, 22, 29), occurrences.map {
            java.time.Instant.ofEpochMilli(it.startEpochMillis).atZone(berlin).dayOfMonth
        })
        assertTrue(occurrences.all { it.event == anchor })
        assertTrue(occurrences.all { java.time.Instant.ofEpochMilli(it.startEpochMillis).atZone(berlin).hour == 9 })
    }

    @Test fun eventAtExclusiveEndIsNotIncluded() {
        val event = event(LocalDate.of(2026, 3, 1), 0)
        assertTrue(MonthBoard.days(YearMonth.of(2026, 2), listOf(event), istanbul).all { it.occurrences.isEmpty() })
    }
}
