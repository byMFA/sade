package dev.sade.core

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class UpcomingAgendaTest {
    private val zone = "Europe/Istanbul"
    private fun time(value: String, zoneId: String = zone) =
        ZonedDateTime.parse("$value[$zoneId]").toInstant().toEpochMilli()
    private val now = time("2026-12-04T10:00:00+03:00")
    private fun event(id: String, date: String, weekly: Boolean = false, duration: Int = 60) =
        CalendarEvent(id, id, time(date), duration, repeatWeekly = weekly, repeatZoneId = zone)

    @Test fun emptyInputDoesNotInventPlans() {
        assertTrue(UpcomingAgenda.nextOccurrences(emptyList(), now).isEmpty())
    }

    @Test fun aSingleOneOffAppearsOnlyOnce() {
        val event = event("basket", "2026-12-05T13:00:00+03:00")
        assertEquals(listOf(EventOccurrence(event, event.startEpochMillis)), UpcomingAgenda.nextOccurrences(listOf(event), now))
    }

    @Test fun closestSixOneOffsAreSortedAndCapped() {
        val events = (9 downTo 1).map { day -> event("plan-$day", "2026-12-${(day + 4).toString().padStart(2, '0')}T13:00:00+03:00") }
        val found = UpcomingAgenda.nextOccurrences(events, now)
        assertEquals(6, found.size)
        assertEquals((1..6).map { "plan-$it" }, found.map { it.event.id })
    }

    @Test fun oneWeeklySeriesFillsSixActualWeeks() {
        val event = event("basket", "2026-12-06T13:00:00+03:00", weekly = true)
        val found = UpcomingAgenda.nextOccurrences(listOf(event), now)
        assertEquals(6, found.size)
        assertEquals((0L..5L).map { ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(event.startEpochMillis), ZoneId.of(zone)).plusWeeks(it).toInstant().toEpochMilli() }, found.map { it.startEpochMillis })
        assertTrue(found.all { it.event === event })
    }

    @Test fun weeklyInstancesInterleaveWithOtherPlans() {
        val weekly = event("basket", "2026-12-06T13:00:00+03:00", weekly = true)
        val coffee = event("kahve", "2026-12-05T18:30:00+03:00")
        val doctor = event("doktor", "2026-12-10T09:00:00+03:00")
        val found = UpcomingAgenda.nextOccurrences(listOf(weekly, doctor, coffee), now)
        assertEquals(listOf("kahve", "basket", "doktor", "basket", "basket", "basket"), found.map { it.event.id })
        assertEquals(found.map { it.startEpochMillis }.sorted(), found.map { it.startEpochMillis })
    }

    @Test fun twoWeeklySeriesAreChronologicalWithoutRepeatedInstance() {
        val friday = event("friday", "2026-12-04T13:00:00+03:00", weekly = true)
        val sunday = event("sunday", "2026-12-06T13:00:00+03:00", weekly = true)
        val found = UpcomingAgenda.nextOccurrences(listOf(sunday, friday), now)
        assertEquals(listOf("friday", "sunday", "friday", "sunday", "friday", "sunday"), found.map { it.event.id })
        assertEquals(6, found.map { it.event.id to it.startEpochMillis }.distinct().size)
    }

    @Test fun ongoingPlanIsIncludedBeforeFutureOnes() {
        val ongoing = event("ongoing", "2026-12-04T09:30:00+03:00")
        val future = event("future", "2026-12-04T10:30:00+03:00")
        assertEquals(listOf("ongoing", "future"), UpcomingAgenda.nextOccurrences(listOf(future, ongoing), now).map { it.event.id })
    }

    @Test fun endedOneOffsAreExcluded() {
        val ended = event("past", "2026-12-04T09:00:00+03:00")
        assertTrue(UpcomingAgenda.nextOccurrences(listOf(ended), now).isEmpty())
    }

    @Test fun weeklyPastAnchorStartsWithItsNextActualDate() {
        val weekly = event("basket", "2026-11-01T13:00:00+03:00", weekly = true)
        assertEquals(time("2026-12-06T13:00:00+03:00"), UpcomingAgenda.nextOccurrences(listOf(weekly), now).first().startEpochMillis)
    }

    @Test fun duplicateSeriesInputDoesNotDuplicateInstances() {
        val weekly = event("basket", "2026-12-06T13:00:00+03:00", weekly = true)
        val found = UpcomingAgenda.nextOccurrences(listOf(weekly, weekly), now)
        assertEquals(6, found.size)
        assertEquals(6, found.map { it.event.id to it.startEpochMillis }.distinct().size)
    }

    @Test fun simultaneousDistinctPlansBothRemainWithStableTieOrder() {
        val b = event("b", "2026-12-05T13:00:00+03:00")
        val a = b.copy(id = "a")
        assertEquals(listOf("a", "b"), UpcomingAgenda.nextOccurrences(listOf(b, a), now).map { it.event.id })
    }

    @Test fun zeroAndNegativeLimitsReturnNoItems() {
        val event = event("basket", "2026-12-06T13:00:00+03:00", weekly = true)
        assertTrue(UpcomingAgenda.nextOccurrences(listOf(event), now, 0).isEmpty())
        assertTrue(UpcomingAgenda.nextOccurrences(listOf(event), now, -5).isEmpty())
    }

    @Test fun excessiveLimitIsBounded() {
        val event = event("basket", "2026-12-06T13:00:00+03:00", weekly = true)
        assertEquals(1_000, UpcomingAgenda.nextOccurrences(listOf(event), now, Int.MAX_VALUE).size)
    }

    @Test fun endOfEpochHasNoUnboundedAdvancement() {
        val event = CalendarEvent("last", "last", Long.MAX_VALUE, repeatWeekly = true, repeatZoneId = zone)
        assertTrue(UpcomingAgenda.nextOccurrences(listOf(event), Long.MAX_VALUE).isEmpty())
    }

    @Test fun daylightSavingGapDoesNotShiftFollowingWeeklyDates() {
        val newYork = "America/New_York"
        val event = CalendarEvent("dst", "dst", time("2027-03-07T02:30:00-05:00", newYork), repeatWeekly = true, repeatZoneId = newYork)
        val found = UpcomingAgenda.nextOccurrences(listOf(event), time("2027-03-06T10:00:00-05:00", newYork), 3)
        assertEquals(listOf(2, 3, 2), found.map { java.time.Instant.ofEpochMilli(it.startEpochMillis).atZone(ZoneId.of(newYork)).hour })
    }
}
