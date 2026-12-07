package dev.sade.app.prayer

import dev.sade.core.Prayer
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class PrayerNotificationTimelineTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private val date = LocalDate.of(2026, 12, 7)
    private val clocks = Prayer.entries.mapIndexed { index, prayer -> prayer to LocalTime.of(6 + index * 2, 0) }.toMap()
    private fun at(day: LocalDate = date, hour: Int, minute: Int = 0) = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test fun beforeFirstMomentUsesPreviousEveningAndTodaysFirst() {
        val timeline = PrayerNotificationTimeline.build(mapOf(date.minusDays(1) to clocks, date to clocks), at(hour = 0, minute = 1))
        assertEquals(Prayer.YATSI, timeline.current?.prayer)
        assertEquals(date.minusDays(1), timeline.current?.date)
        assertEquals(Prayer.SABAH, timeline.next?.prayer)
        assertEquals(date, timeline.next?.date)
        assertEquals(at(hour = 6), timeline.nextBoundaryEpochMillis)
    }

    @Test fun exactPublishedTimeBecomesCurrentWithoutMinuteDelay() {
        val timeline = PrayerNotificationTimeline.build(mapOf(date to clocks), at(hour = 6))
        assertEquals(Prayer.SABAH, timeline.current?.prayer)
        assertEquals(Prayer.entries[1], timeline.next?.prayer)
        assertEquals(at(hour = 8), timeline.nextBoundaryEpochMillis)
    }

    @Test fun afterLastMomentNextDayFirstIsShownButMidnightRefreshWins() {
        val timeline = PrayerNotificationTimeline.build(mapOf(date to clocks, date.plusDays(1) to clocks), at(hour = 23))
        assertEquals(Prayer.YATSI, timeline.current?.prayer)
        assertEquals(date.plusDays(1), timeline.next?.date)
        assertEquals(at(day = date.plusDays(1), hour = 0), timeline.nextBoundaryEpochMillis)
    }

    @Test fun midnightUsesNewDaysPublishedClocksNotYesterdayClockCopy() {
        val tomorrow = clocks.mapValues { (_, time) -> time.plusMinutes(7) }
        val timeline = PrayerNotificationTimeline.build(mapOf(date to clocks, date.plusDays(1) to tomorrow), at(day = date.plusDays(1), hour = 0))
        assertEquals(LocalTime.of(6, 7), timeline.daily.first().time)
        assertEquals(LocalTime.of(6, 7), timeline.next?.time)
        assertEquals(date.plusDays(1), timeline.date)
    }

    @Test fun missingTodaysTableNeverDisplaysAnotherDaysTimings() {
        val timeline = PrayerNotificationTimeline.build(mapOf(date.minusDays(1) to clocks), at(hour = 9))
        assertTrue(timeline.daily.isEmpty())
        assertNull(timeline.current)
        assertNull(timeline.next)
        assertEquals(at(hour = 9, minute = 30), timeline.nextBoundaryEpochMillis)
    }

    @Test fun partialDailyMapIsNotPromotedToCompleteNotification() {
        val timeline = PrayerNotificationTimeline.build(mapOf(date to (clocks - Prayer.YATSI)), at(hour = 9))
        assertTrue(timeline.daily.isEmpty())
        assertNull(timeline.next)
    }

    @Test fun networkRefreshTargetsNextLocalDayAtFivePastMidnight() {
        assertEquals(at(day = date.plusDays(1), hour = 0, minute = 5),
            PrayerNotificationTimeline.nextDailyRefresh(at(hour = 23, minute = 59)))
    }

    @Test fun dailyRefreshUsesCalendarDayAcrossDstRatherThanFixed24Hours() {
        val dstZone = ZoneId.of("America/New_York")
        val spring = LocalDate.of(2026, 3, 8)
        val now = spring.atTime(0, 5).atZone(dstZone).toInstant().toEpochMilli()
        val expected = spring.plusDays(1).atTime(0, 5).atZone(dstZone).toInstant().toEpochMilli()
        assertEquals(expected, PrayerNotificationTimeline.nextDailyRefresh(now, dstZone))
        assertEquals(23 * 60 * 60_000L, expected - now)
    }
}
