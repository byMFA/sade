package dev.sade.core

import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class WeeklyRecurrenceTest {
    private val istanbul = "Europe/Istanbul"
    private fun time(value: String, zone: String = istanbul): Long =
        ZonedDateTime.parse("$value[$zone]").toInstant().toEpochMilli()
    private fun event(
        start: String = "2026-12-04T13:00:00+03:00",
        zone: String = istanbul,
        weekly: Boolean = true,
        duration: Int = 60
    ) = CalendarEvent(id = "basket", title = "Basket antrenmanı", startEpochMillis = time(start, zone),
        durationMinutes = duration, repeatWeekly = weekly, repeatZoneId = zone)
    private fun next(event: CalendarEvent, after: String, ongoing: Boolean = true, zone: String = istanbul) =
        WeeklyRecurrence.nextOccurrence(event, time(after, zone), ongoing)

    @Test fun futureAnchorIsFirstOccurrence() {
        val event = event()
        assertEquals(event.startEpochMillis, next(event, "2026-12-03T10:00:00+03:00")!!.startEpochMillis)
    }

    @Test fun oldAnchorAdvancesToNextWeek() {
        assertEquals(time("2026-12-11T13:00:00+03:00"), next(event(), "2026-12-05T10:00:00+03:00")!!.startEpochMillis)
    }

    @Test fun exactStartIsOngoing() {
        val event = event()
        assertEquals(event.startEpochMillis, WeeklyRecurrence.nextOccurrence(event, event.startEpochMillis, true)!!.startEpochMillis)
    }

    @Test fun strictlyFutureSkipsExactStart() {
        val event = event()
        assertEquals(time("2026-12-11T13:00:00+03:00"), WeeklyRecurrence.nextOccurrence(event, event.startEpochMillis, false)!!.startEpochMillis)
    }

    @Test fun currentOccurrenceRemainsUntilEnd() {
        val event = event()
        val occurrence = next(event, "2026-12-04T13:59:59+03:00")!!
        assertEquals(event.startEpochMillis, occurrence.startEpochMillis)
        assertEquals(time("2026-12-04T14:00:00+03:00"), occurrence.endEpochMillis)
    }

    @Test fun exactEndAdvancesToNextWeek() {
        assertEquals(time("2026-12-11T13:00:00+03:00"), next(event(), "2026-12-04T14:00:00+03:00")!!.startEpochMillis)
    }

    @Test fun nextFutureFromOngoingSkipsToNextWeek() {
        assertEquals(time("2026-12-11T13:00:00+03:00"), next(event(), "2026-12-04T13:30:00+03:00", false)!!.startEpochMillis)
    }

    @Test fun futureWeekSameDayBeforeTimeStillReturnsThisWeek() {
        assertEquals(time("2026-12-11T13:00:00+03:00"), next(event(), "2026-12-11T12:59:00+03:00")!!.startEpochMillis)
    }

    @Test fun preservesFridayAndWallClockAcrossNewYear() {
        val event = event("2026-12-25T13:00:00+03:00")
        assertEquals(time("2027-01-01T13:00:00+03:00"), next(event, "2026-12-31T23:00:00+03:00")!!.startEpochMillis)
    }

    @Test fun rangeStartIsInclusiveAndEndExclusive() {
        val event = event()
        val found = WeeklyRecurrence.occurrencesBetween(event, event.startEpochMillis, time("2026-12-18T13:00:00+03:00"))
        assertEquals(listOf(event.startEpochMillis, time("2026-12-11T13:00:00+03:00")), found.map { it.startEpochMillis })
    }

    @Test fun occurrencesNeverPrecedeAnchor() {
        val event = event()
        val found = WeeklyRecurrence.occurrencesBetween(event, time("2025-01-01T00:00:00+03:00"), time("2026-12-05T00:00:00+03:00"))
        assertEquals(listOf(event.startEpochMillis), found.map { it.startEpochMillis })
    }

    @Test fun halfOpenDayRangeHasNoDuplicateAcrossAdjacentDays() {
        val event = event()
        val before = WeeklyRecurrence.occurrencesBetween(event, time("2026-12-03T00:00:00+03:00"), time("2026-12-04T00:00:00+03:00"))
        val day = WeeklyRecurrence.occurrencesBetween(event, time("2026-12-04T00:00:00+03:00"), time("2026-12-05T00:00:00+03:00"))
        assertTrue(before.isEmpty())
        assertEquals(1, day.size)
    }

    @Test fun outputCountIsCapped() {
        val found = WeeklyRecurrence.occurrencesBetween(event(), 0L, time("2030-01-01T00:00:00+03:00"), maxCount = 3)
        assertEquals(3, found.size)
        assertEquals(3, found.map { it.startEpochMillis }.distinct().size)
    }

    @Test fun defaultOutputCapStopsAtFiveHundred() {
        assertEquals(500, WeeklyRecurrence.occurrencesBetween(event(), 0L, time("2100-01-01T00:00:00+03:00")).size)
    }

    @Test fun emptyOrInvertedRangeReturnsNothing() {
        val event = event()
        assertTrue(WeeklyRecurrence.occurrencesBetween(event, 100L, 100L).isEmpty())
        assertTrue(WeeklyRecurrence.occurrencesBetween(event, 101L, 100L).isEmpty())
        assertTrue(WeeklyRecurrence.occurrencesBetween(event, 0L, Long.MAX_VALUE, maxCount = 0).isEmpty())
        assertTrue(WeeklyRecurrence.occurrencesBetween(event, 0L, Long.MAX_VALUE, maxCount = -1).isEmpty())
    }

    @Test fun occurrenceMembershipIsExactToTheMillisecond() {
        val event = event()
        val second = time("2026-12-11T13:00:00+03:00")
        assertTrue(WeeklyRecurrence.isOccurrence(event, event.startEpochMillis))
        assertTrue(WeeklyRecurrence.isOccurrence(event, second))
        assertFalse(WeeklyRecurrence.isOccurrence(event, second + 1))
        assertFalse(WeeklyRecurrence.isOccurrence(event, second - 1))
        assertFalse(WeeklyRecurrence.isOccurrence(event, second + 24 * 60 * 60_000L))
        assertFalse(WeeklyRecurrence.isOccurrence(event, event.startEpochMillis - 7 * 24 * 60 * 60_000L))
    }

    @Test fun nonweeklyFutureIsReturnedOnce() {
        val event = event(weekly = false)
        assertEquals(event.startEpochMillis, next(event, "2026-12-03T10:00:00+03:00")!!.startEpochMillis)
        assertEquals(1, WeeklyRecurrence.occurrencesBetween(event, 0L, Long.MAX_VALUE).size)
    }

    @Test fun nonweeklyOngoingIsReturned() {
        val event = event(weekly = false)
        assertEquals(event.startEpochMillis, next(event, "2026-12-04T13:30:00+03:00")!!.startEpochMillis)
        assertNull(next(event, "2026-12-04T13:30:00+03:00", false))
    }

    @Test fun nonweeklyEndedHasNoFutureInstances() {
        val event = event(weekly = false)
        assertNull(next(event, "2026-12-04T14:00:00+03:00"))
        assertNull(next(event, "2026-12-11T10:00:00+03:00"))
        assertFalse(WeeklyRecurrence.isOccurrence(event, time("2026-12-11T13:00:00+03:00")))
    }

    @Test fun disablingWeeklyDoesNotLeaveVirtualFutureEvent() {
        val event = event().copy(repeatWeekly = false)
        assertNull(next(event, "2026-12-05T00:00:00+03:00"))
        assertTrue(WeeklyRecurrence.occurrencesBetween(event, time("2026-12-05T00:00:00+03:00"), Long.MAX_VALUE).isEmpty())
    }

    @Test fun springForwardKeepsLocalHourRatherThanAdding168Hours() {
        val zone = "America/New_York"
        val event = event("2027-03-07T09:00:00-05:00", zone)
        val found = WeeklyRecurrence.occurrencesBetween(event, event.startEpochMillis, time("2027-03-22T00:00:00-04:00", zone))
        assertEquals(listOf(9, 9, 9), found.map { instantHour(it.startEpochMillis, zone) })
        assertEquals(167 * 60 * 60_000L, found[1].startEpochMillis - found[0].startEpochMillis)
    }

    @Test fun fallBackKeepsLocalHourAcross169HourWeek() {
        val zone = "America/New_York"
        val event = event("2027-10-31T09:00:00-04:00", zone)
        val found = WeeklyRecurrence.occurrencesBetween(event, event.startEpochMillis, time("2027-11-15T00:00:00-05:00", zone))
        assertEquals(listOf(9, 9, 9), found.map { instantHour(it.startEpochMillis, zone) })
        assertEquals(169 * 60 * 60_000L, found[1].startEpochMillis - found[0].startEpochMillis)
    }

    @Test fun nonexistentSpringTimeMovesOnlyThatOccurrence() {
        val zone = "America/New_York"
        val event = event("2027-03-07T02:30:00-05:00", zone)
        val found = WeeklyRecurrence.occurrencesBetween(event, event.startEpochMillis, time("2027-03-22T00:00:00-04:00", zone))
        assertEquals(listOf(2, 3, 2), found.map { instantHour(it.startEpochMillis, zone) })
        assertEquals(time("2027-03-14T03:30:00-04:00", zone), found[1].startEpochMillis)
        assertEquals(time("2027-03-21T02:30:00-04:00", zone), found[2].startEpochMillis)
    }

    @Test fun autumnOverlapCreatesOnlyOneInstanceAtEarlierOffset() {
        val zone = "America/New_York"
        val event = event("2027-10-31T01:30:00-04:00", zone)
        val found = WeeklyRecurrence.occurrencesBetween(event, time("2027-11-07T00:00:00-04:00", zone), time("2027-11-08T00:00:00-05:00", zone))
        assertEquals(1, found.size)
        assertEquals(time("2027-11-07T01:30:00-04:00", zone), found.single().startEpochMillis)
        assertFalse(WeeklyRecurrence.isOccurrence(event, time("2027-11-07T01:30:00-05:00", zone)))
    }

    @Test fun explicitlySavedLaterOverlapAnchorIsPreserved() {
        val zone = "America/New_York"
        val event = event("2027-11-07T01:30:00-05:00", zone)
        assertEquals(event.startEpochMillis, next(event, "2027-11-07T00:00:00-04:00", zone = zone)!!.startEpochMillis)
        assertTrue(WeeklyRecurrence.isOccurrence(event, event.startEpochMillis))
    }

    @Test fun longDurationCanIncludePreviousWeeklyOccurrenceAcrossDst() {
        val zone = "America/New_York"
        val event = event("2027-03-07T09:00:00-05:00", zone, duration = 7 * 24 * 60)
        val occurrence = next(event, "2027-03-14T09:30:00-04:00", zone = zone)!!
        assertEquals(event.startEpochMillis, occurrence.startEpochMillis)
    }

    @Test fun longPastAnchorJumpsDirectlyToRelevantWeek() {
        val anchor = ZonedDateTime.of(1900, 1, 5, 13, 0, 0, 0, ZoneId.of(istanbul)).toInstant().toEpochMilli()
        val event = event().copy(startEpochMillis = anchor)
        val after = time("2400-01-01T12:00:00+03:00")
        val occurrence = WeeklyRecurrence.nextOccurrence(event, after, false)!!
        val local = java.time.Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(ZoneId.of(istanbul))
        assertTrue(occurrence.startEpochMillis > after)
        assertTrue(occurrence.startEpochMillis - after <= 8 * 24 * 60 * 60_000L)
        assertEquals(java.time.DayOfWeek.FRIDAY, local.dayOfWeek)
        assertEquals(13, local.hour)
    }

    @Test fun invalidAndEmptyZoneFallBackToCurrentZone() {
        val before = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(istanbul))
            val expected = next(event(), "2026-12-05T10:00:00+03:00")!!.startEpochMillis
            assertEquals(expected, next(event().copy(repeatZoneId = "Invalid/Place"), "2026-12-05T10:00:00+03:00")!!.startEpochMillis)
            assertEquals(expected, next(event().copy(repeatZoneId = ""), "2026-12-05T10:00:00+03:00")!!.startEpochMillis)
        } finally { TimeZone.setDefault(before) }
    }

    @Test fun occurrenceRetainsOriginalSeriesIdentityAndAnchor() {
        val event = event()
        val found = next(event, "2026-12-10T10:00:00+03:00")!!
        assertEquals("basket", found.event.id)
        assertEquals(event, found.event)
        assertNotEquals(found.startEpochMillis, found.event.startEpochMillis)
    }

    @Test fun modelDefaultsDoNotMakeOldEventsRecurring() {
        val event = CalendarEvent(title = "Eski plan", startEpochMillis = 0L)
        assertFalse(event.repeatWeekly)
        assertEquals("", event.repeatZoneId)
    }

    @Test fun noOccurrenceAfterMaximumEpoch() {
        assertNull(WeeklyRecurrence.nextOccurrence(event(), Long.MAX_VALUE))
        assertNull(WeeklyRecurrence.nextOccurrence(event(), Long.MAX_VALUE, false))
    }

    @Test fun voiceRepeatingCommandPointsToTheWeeklyButton() {
        val parsed = TurkishEventParser().parse("her cuma saat 13'te basket", ZonedDateTime.of(2026, 12, 4, 10, 0, 0, 0, ZoneId.of(istanbul)))
        assertTrue(parsed is ParseResult.NeedsInput)
        assertTrue((parsed as ParseResult.NeedsInput).message.contains("Her hafta tekrarla"))
    }

    private fun instantHour(value: Long, zone: String) = java.time.Instant.ofEpochMilli(value).atZone(ZoneId.of(zone)).hour
}
