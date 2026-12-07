package dev.sade.app.prayer

import dev.sade.core.Prayer
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class PrayerCountdownTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private val date = LocalDate.of(2026, 12, 7)
    private val clocks = mapOf(
        Prayer.SABAH to LocalTime.of(6, 16), Prayer.GUNES to LocalTime.of(7, 49),
        Prayer.OGLE to LocalTime.of(12, 39), Prayer.IKINDI to LocalTime.of(14, 59),
        Prayer.AKSAM to LocalTime.of(17, 20), Prayer.YATSI to LocalTime.of(18, 47),
    )
    private fun at(hour: Int, minute: Int = 0, second: Int = 0, day: LocalDate = date) =
        day.atTime(hour, minute, second).atZone(zone).toInstant().toEpochMilli()
    private fun countdown(now: Long, days: Map<LocalDate, Map<Prayer, LocalTime>> = mapOf(date to clocks)) =
        PrayerCountdown.from(PrayerNotificationTimeline.build(days, now), now)

    @Test fun afterSabahCountdownSkipsSunriseAndTargetsOgle() {
        val result = countdown(at(7))!!
        assertEquals("Öğle vaktine", result.caption)
        assertEquals(Prayer.OGLE, result.nextPrayer)
        assertEquals(at(12, 39), result.targetEpochMillis)
        assertEquals("5 sa 39 dk", result.remainingText(at(7)))
    }

    @Test fun sunriseGapNamesNextPrayerInsteadOfInventingSunrisePrayerWindow() {
        val result = countdown(at(9))!!
        assertEquals("Öğle vaktine", result.caption)
        assertEquals(Prayer.OGLE, result.nextPrayer)
        assertEquals(at(12, 39), result.targetEpochMillis)
    }

    @Test fun afternoonCountdownKeepsStableCaptionAsMinutesChange() {
        val result = countdown(at(13))!!
        assertEquals("İkindi vaktine", result.caption)
        assertEquals(Prayer.IKINDI, result.nextPrayer)
        assertEquals("1 sa 59 dk", result.remainingText(at(13)))
        assertEquals("1 sa 58 dk", result.remainingText(at(13, 1)))
        assertEquals("İkindi vaktine", result.caption)
    }

    @Test fun yatsiCountdownCrossesMidnightUsingTomorrowsActualSabah() {
        val tomorrow = clocks + (Prayer.SABAH to LocalTime.of(6, 17))
        val result = countdown(at(23), mapOf(date to clocks, date.plusDays(1) to tomorrow))!!
        assertEquals("Sabah vaktine", result.caption)
        assertEquals(Prayer.SABAH, result.nextPrayer)
        assertEquals(at(6, 17, day = date.plusDays(1)), result.targetEpochMillis)
        assertEquals("7 sa 17 dk", result.remainingText(at(23)))
    }

    @Test fun missingTomorrowDoesNotReuseTodaysSabahAsUpcomingPrayer() {
        assertNull(countdown(at(23)))
    }

    @Test fun missingCurrentDayDoesNotCountDownFromAdjacentTable() {
        assertNull(countdown(at(13), mapOf(date.minusDays(1) to clocks, date.plusDays(1) to clocks)))
    }

    @Test fun partialCurrentDayHasNoCountdown() {
        assertNull(countdown(at(13), mapOf(date to (clocks - Prayer.GUNES))))
    }

    @Test fun unknownPreviousEveningOnlyNamesTheUpcomingSabah() {
        val result = countdown(at(1))!!
        assertEquals("Sabah vaktine", result.caption)
        assertEquals(Prayer.SABAH, result.nextPrayer)
        assertEquals(at(6, 16), result.targetEpochMillis)
    }

    @Test fun knownPreviousYatsiStillNamesUpcomingSabah() {
        val result = countdown(at(1), mapOf(date.minusDays(1) to clocks, date to clocks))!!
        assertEquals("Sabah vaktine", result.caption)
        assertEquals(Prayer.SABAH, result.nextPrayer)
        assertEquals(at(6, 16), result.targetEpochMillis)
    }

    @Test fun subMinuteTimeRoundsUpAndExpiredTextNeverTurnsNegative() {
        val result = PrayerCountdown("Öğle vaktine", at(12, 39), Prayer.OGLE)
        assertEquals("1 dk", result.remainingText(at(12, 38, 59)))
        assertEquals("2 dk", result.remainingText(at(12, 37, 59)))
        assertEquals("1 sa", result.remainingText(at(11, 39)))
        assertEquals("0 dk", result.remainingText(at(12, 39)))
        assertEquals("0 dk", result.remainingText(at(13)))
    }

    @Test fun exactPrayerBoundaryUsesNextPrayerFromThePublishedDailyTable() {
        val before = PrayerNotificationTimeline.build(mapOf(date to clocks), at(12, 38, 59))
        assertEquals("İkindi vaktine", PrayerCountdown.from(before, at(12, 39))?.caption)
        assertEquals("Öğle vaktine", countdown(at(7, 49))?.caption)
        assertEquals("İkindi vaktine", countdown(at(12, 39))?.caption)
        assertEquals("Öğle vaktine", countdown(at(6, 16))?.caption)
    }
}
