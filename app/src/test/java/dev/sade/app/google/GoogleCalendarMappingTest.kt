package dev.sade.app.google

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class GoogleCalendarMappingTest {
    private val utc = ZoneId.of("UTC")
    private fun row(start: String = "2026-12-06T13:00:00Z", end: String = "2026-12-06T14:00:00Z",
                    allDay: Boolean = false, weekly: Boolean = false) = GoogleCalendarRow(
        accountName = "me@example.com", calendarKey = "primary", eventKey = "provider-id", providerEventId = 42L,
        title = "Basket antrenmanı", beginEpochMillis = Instant.parse(start).toEpochMilli(),
        endEpochMillis = Instant.parse(end).toEpochMilli(), allDay = allDay, weekly = weekly)
    private fun map(value: GoogleCalendarRow, zone: ZoneId = utc,
                    from: LocalDate = LocalDate.of(2026, 1, 1), until: LocalDate = LocalDate.of(2027, 1, 1)) =
        GoogleCalendarMapping.map(value, from, until, zone)

    @Test fun allDayKeepsItsUtcCalendarDateInWesternTimeZone() {
        val event = map(row("2026-12-06T00:00:00Z", "2026-12-07T00:00:00Z", allDay = true),
            ZoneId.of("America/Los_Angeles")).single()
        val date = Instant.ofEpochMilli(event.startEpochMillis).atZone(ZoneId.of("America/Los_Angeles"))
        assertEquals(LocalDate.of(2026, 12, 6), date.toLocalDate())
        assertEquals(0, date.hour)
        assertTrue(event.allDay)
    }

    @Test fun allDaySpansDstWithActualLocalDayDurations() {
        val spring = map(row("2026-03-08T00:00:00Z", "2026-03-09T00:00:00Z", allDay = true), ZoneId.of("America/New_York")).single()
        val autumn = map(row("2026-11-01T00:00:00Z", "2026-11-02T00:00:00Z", allDay = true), ZoneId.of("America/New_York")).single()
        assertEquals(23 * 60, spring.durationMinutes)
        assertEquals(25 * 60, autumn.durationMinutes)
    }

    @Test fun multiDayReservationExpandsDailyAndClipsOnlyAtRequestedWindow() {
        val events = map(row("2026-12-03T00:00:00Z", "2026-12-10T00:00:00Z", allDay = true),
            from = LocalDate.of(2026, 12, 5), until = LocalDate.of(2026, 12, 8))
        assertEquals(listOf(5, 6, 7), events.map { Instant.ofEpochMilli(it.startEpochMillis).atZone(utc).dayOfMonth })
        assertEquals(3, events.map { it.id }.distinct().size)
    }

    @Test fun expandedWeeklyOccurrenceIsNotRepeatedAgainBySade() {
        val first = map(row(weekly = true)).single()
        val second = map(row("2026-12-13T13:00:00Z", "2026-12-13T14:00:00Z", weekly = true)).single()
        assertFalse(first.repeatWeekly)
        assertTrue(first.sourceWeekly)
        assertNotEquals(first.id, second.id)
    }

    @Test fun stableIdSurvivesTitleAndTimeZoneChangesButSeparatesAccounts() {
        val original = map(row()).single()
        val edited = map(row().copy(title = "Yeni başlık"), ZoneId.of("Asia/Tokyo")).single()
        val other = map(row().copy(accountName = "other@example.com")).single()
        assertEquals(original.id, edited.id)
        assertNotEquals(original.id, other.id)
        assertTrue(original.id.startsWith("gcal:"))
        assertTrue(original.id.length <= 100)
    }

    @Test fun timedLongReservationRetainsItsFullEndInsteadOfSevenDayTruncation() {
        val event = map(row("2026-12-01T13:00:00Z", "2026-12-20T13:00:00Z")).single()
        assertEquals(19 * 24 * 60, event.durationMinutes)
    }

    @Test fun invalidRangesAreIgnoredAndTitleLimitDoesNotSplitUnicode() {
        assertTrue(map(row("2026-12-06T13:00:00Z", "2026-12-06T12:00:00Z")).isEmpty())
        val event = map(row().copy(title = "a".repeat(299) + "🏀")).single()
        assertEquals(299, event.title.length)
        assertFalse(event.title.last().isHighSurrogate())
    }
}
