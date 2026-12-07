package dev.sade.core

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class TurkishEventParserTest {
    private val parser = TurkishEventParser()
    private val now = ZonedDateTime.of(2026, 12, 4, 10, 0, 0, 0, ZoneId.of("Europe/Istanbul"))
    private fun event(command: String, reference: ZonedDateTime = now): CalendarEvent {
        val result = parser.parse(command, reference)
        assertTrue("$command: $result", result is ParseResult.Success)
        return (result as ParseResult.Success).event
    }
    private fun assertStart(event: CalendarEvent, year: Int, month: Int, day: Int, hour: Int, minute: Int = 0) {
        assertEquals(ZonedDateTime.of(year, month, day, hour, minute, 0, 0, now.zone).toInstant().toEpochMilli(), event.startEpochMillis)
    }
    @Test fun originalCommand() {
        val event = event("yarın 13.00 da basket antremanı takvime ekle")
        assertStart(event, 2026, 12, 5, 13)
        assertEquals("Basket antremanı", event.title)
        assertEquals(60, event.durationMinutes)
    }
    @Test fun apostropheAndColon() { assertStart(event("Yarın 13:45'te diş randevusu ekle"), 2026, 12, 5, 13, 45) }
    @Test fun todayFuture() { assertStart(event("bugün saat 14'te kahve"), 2026, 12, 4, 14) }
    @Test fun dayAfterTomorrow() { assertStart(event("öbür gün saat 9'da yürüyüş"), 2026, 12, 6, 9) }
    @Test fun alternateDayAfterTomorrow() { assertStart(event("yarından sonraki gün 09.30 yürüyüş"), 2026, 12, 6, 9, 30) }
    @Test fun relativeDayCount() { assertStart(event("3 gün sonra saat 11'de toplantı"), 2026, 12, 7, 11) }
    @Test fun weekday() { assertStart(event("pazartesi 18.00 pilates takvime ekle"), 2026, 12, 7, 18) }
    @Test fun sameWeekdayFutureUsesToday() { assertStart(event("cuma saat 13'te basket"), 2026, 12, 4, 13) }
    @Test fun sameWeekdayPastUsesNextWeek() { assertStart(event("cuma saat 9'da basket"), 2026, 12, 11, 9) }
    @Test fun explicitlyNextSameWeekday() { assertStart(event("gelecek cuma saat 13'te basket"), 2026, 12, 11, 13) }
    @Test fun explicitMonthAndYear() { assertStart(event("12 Aralık 2026 saat 11'de brunch"), 2026, 12, 12, 11) }
    @Test fun explicitMonthWithoutYear() { assertStart(event("12 Aralık'ta 11.15 brunch"), 2026, 12, 12, 11, 15) }
    @Test fun numericDateNeverBecomesClock() { assertStart(event("12.12.2026 saat 13'te brunch"), 2026, 12, 12, 13) }
    @Test fun spokenNumber() { assertStart(event("yarın saat on üçte basket antrenmanı"), 2026, 12, 5, 13) }
    @Test fun spokenHourAndPeriod() { assertStart(event("yarın akşam sekizde yemek"), 2026, 12, 5, 20) }
    @Test fun periodAndBareHour() { assertStart(event("yarın akşam 8 yemek"), 2026, 12, 5, 20) }
    @Test fun halfHour() { assertStart(event("yarın saat üç buçukta ders"), 2026, 12, 5, 3, 30) }
    @Test fun quarterPastSpoken() { assertStart(event("yarın akşam üçü çeyrek geçe ders"), 2026, 12, 5, 15, 15) }
    @Test fun quarterToSpoken() { assertStart(event("yarın akşam dokuza çeyrek kala ders"), 2026, 12, 5, 20, 45) }
    @Test fun quarterToNumeric() { assertStart(event("yarın 13'e çeyrek kala ders"), 2026, 12, 5, 12, 45) }
    @Test fun quarterBeforeMidnight() { assertStart(event("yarın gece on ikiye çeyrek kala ders"), 2026, 12, 5, 23, 45) }
    @Test fun explicitDuration() { assertEquals(90, event("yarın saat 13'te 90 dakika basket antrenmanı").durationMinutes) }
    @Test fun threeDigitDurationWithSuffix() { assertEquals(120, event("yarın saat 13'te 120 dakikalık basket antrenmanı").durationMinutes) }
    @Test fun hugeNumericDurationIsNeverIgnored() { assertTrue(parser.parse("yarın saat 13'te 9999999999999999 dakika basket", now) is ParseResult.NeedsInput) }
    @Test fun durationMultiplicationCannotOverflow() { assertTrue(parser.parse("yarın saat 13'te 17895698 saat basket", now) is ParseResult.NeedsInput) }
    @Test fun spokenDuration() { assertEquals(120, event("yarın saat 13'te iki saat basket antrenmanı").durationMinutes) }
    @Test fun futureYearRolloverRelative() {
        val reference = now.withMonth(12).withDayOfMonth(31)
        assertStart(event("yarın saat 13'te yürüyüş", reference), 2027, 1, 1, 13)
    }
    @Test fun respectsReferenceTimezone() {
        val reference = now.withZoneSameInstant(ZoneId.of("America/New_York"))
        val actual = event("yarın saat 13'te basket", reference)
        assertEquals(reference.toLocalDate().plusDays(1).atTime(13, 0).atZone(reference.zone).toInstant().toEpochMilli(), actual.startEpochMillis)
    }
    @Test fun daylightSavingGapRequiresNewTime() {
        val reference = ZonedDateTime.of(2027, 3, 13, 10, 0, 0, 0, ZoneId.of("America/New_York"))
        assertTrue(parser.parse("yarın 02.30 koşu", reference) is ParseResult.NeedsInput)
    }
    @Test fun noSilentDateGuess() { assertTrue(parser.parse("saat 13'te basket", now) is ParseResult.NeedsInput) }
    @Test fun noSilentTimeGuess() { assertTrue(parser.parse("yarın basket ekle", now) is ParseResult.NeedsInput) }
    @Test fun noEmptyTitle() { assertTrue(parser.parse("yarın saat 13'te takvime ekle", now) is ParseResult.NeedsInput) }
    @Test fun passedUnqualifiedHourUsesEveningOnToday() { assertStart(event("bugün saat 9'da basket"), 2026, 12, 4, 21) }
    @Test fun pastExplicitDateRequiresNewDate() { assertTrue(parser.parse("3 Aralık 2026 saat 13'te basket", now) is ParseResult.NeedsInput) }
    @Test fun invalidCalendarDate() { assertTrue(parser.parse("31 Şubat 2027 saat 13'te basket", now) is ParseResult.NeedsInput) }
    @Test fun invalidClock() { assertTrue(parser.parse("yarın 25.90 basket", now) is ParseResult.NeedsInput) }
    @Test fun invalidDuration() { assertTrue(parser.parse("yarın saat 13'te 0 dakika basket", now) is ParseResult.NeedsInput) }
    @Test fun recurrenceIsNotSilentlyDropped() { assertTrue(parser.parse("her pazartesi saat 13'te basket", now) is ParseResult.NeedsInput) }
    @Test fun deleteNeverCreatesEvent() { assertTrue(parser.parse("yarın saat 13'te basket sil", now) is ParseResult.NeedsInput) }
    @Test fun multipleDatesRequireClarification() { assertTrue(parser.parse("yarın bugün saat 13'te basket", now) is ParseResult.NeedsInput) }
    @Test fun multipleRelativeDatesRequireClarification() { assertTrue(parser.parse("yarın veya 3 gün sonra saat 13'te basket", now) is ParseResult.NeedsInput) }
    @Test fun multiplePeriodsRequireClarification() { assertTrue(parser.parse("yarın sabah veya akşam sekizde basket", now) is ParseResult.NeedsInput) }
    @Test fun multipleExplicitDatesRequireClarification() { assertTrue(parser.parse("12 Aralık veya 13 Aralık saat 13'te basket", now) is ParseResult.NeedsInput) }
    @Test fun multipleTimesRequireClarification() { assertTrue(parser.parse("yarın 13.00 veya 14.00 basket", now) is ParseResult.NeedsInput) }
    @Test fun multipleMarkedTimesRequireClarification() { assertTrue(parser.parse("yarın saat 13'te veya saat 14'te basket", now) is ParseResult.NeedsInput) }
    @Test fun multipleDurationsRequireClarification() { assertTrue(parser.parse("yarın saat 13'te 30 dakika veya 1 saat basket", now) is ParseResult.NeedsInput) }
    @Test fun oversizedDurationRequiresClarification() { assertTrue(parser.parse("yarın saat 13'te 2000 dakika basket", now) is ParseResult.NeedsInput) }
    @Test fun oversizedTitleRequiresClarification() { assertTrue(parser.parse("yarın saat 13'te " + "a".repeat(301), now) is ParseResult.NeedsInput) }
    @Test fun oversizedInputRequiresClarification() { assertTrue(parser.parse("a".repeat(2001), now) is ParseResult.NeedsInput) }
    @Test fun emptyInput() { assertTrue(parser.parse(" ", now) is ParseResult.NeedsInput) }

    @Test fun todayAlarmAtSixChoosesRemainingEvening() {
        val actual = event("bugün saat 6 ya alarm kur")
        assertStart(actual, 2026, 12, 4, 18)
        assertEquals("Alarm", actual.title)
    }
    @Test fun todayAlarmSpokenAtSixChoosesRemainingEvening() { assertStart(event("bugün saat altıya alarm kur"), 2026, 12, 4, 18) }
    @Test fun accusativeAlarmTime() { assertStart(event("bugün saat 6'yı alarm kur"), 2026, 12, 4, 18) }
    @Test fun morningSixStillFutureStaysMorning() { assertStart(event("bugün saat 6'da koşu", now.withHour(5)), 2026, 12, 4, 6) }
    @Test fun explicitMorningDoesNotTurnIntoEvening() { assertTrue(parser.parse("bugün sabah saat 6'da koşu", now) is ParseResult.NeedsInput) }
    @Test fun explicitDigitalMorningDoesNotTurnIntoEvening() { assertTrue(parser.parse("bugün 06.00 koşu", now) is ParseResult.NeedsInput) }
    @Test fun leadingZeroHourDoesNotTurnIntoEvening() { assertTrue(parser.parse("bugün saat 06'da koşu", now) is ParseResult.NeedsInput) }
    @Test fun passedBothSameDayOptionsNeverMovesToTomorrow() { assertTrue(parser.parse("bugün saat 6'da koşu", now.withHour(19)) is ParseResult.NeedsInput) }
    @Test fun halfPastChoosesRemainingEvening() { assertStart(event("bugün altı buçukta koşu"), 2026, 12, 4, 18, 30) }
    @Test fun quarterToChoosesRemainingEvening() { assertStart(event("bugün altıya çeyrek kala koşu"), 2026, 12, 4, 17, 45) }
    @Test fun noonDoesNotBecomeMidnightAfterItPasses() { assertTrue(parser.parse("bugün saat 12'de koşu", now.withHour(13)) is ParseResult.NeedsInput) }
    @Test fun explicitEveningWithoutDateMeansToday() { assertStart(event("akşam 6'da yemek"), 2026, 12, 4, 18) }
    @Test fun eveningAlarmWithoutDateMeansToday() {
        val actual = event("akşam 6'ya alarm kur")
        assertStart(actual, 2026, 12, 4, 18)
        assertEquals("Alarm", actual.title)
    }
    @Test fun alarmOnlyWithoutDateMeansToday() { assertStart(event("saat 6 alarm kur"), 2026, 12, 4, 18) }
    @Test fun alarmWithEventNameKeepsTheName() { assertEquals("Basket antrenmanı", event("bugün saat 6'ya basket antrenmanı alarm kur").title) }
    @Test fun explicitTwentyFourHourIsNeverChanged() { assertStart(event("bugün saat 14'te kahve"), 2026, 12, 4, 14) }

    @Test fun clockSuffixNeverEatsTitlePrefix() { assertEquals("Ders", event("yarın 13.00 ders ekle").title) }
    @Test fun clockSuffixNeverEatsCalendarCommandPrefix() { assertTrue(parser.parse("yarın 13.00 takvime ekle", now) is ParseResult.NeedsInput) }

    @Test fun trailingColorSelectsProfileAndIsNotSavedInTitle() {
        val actual = event("yarın saat 13'te basket ekle kırmızı")
        assertEquals(EventPriority.RED, actual.priority)
        assertEquals("Basket", actual.title)
    }
    @Test fun colorBeforeAddCommandAlsoSelectsProfile() {
        val actual = event("yarın saat 13'te basket turuncu takvime ekle")
        assertEquals(EventPriority.ORANGE, actual.priority)
        assertEquals("Basket", actual.title)
    }
    @Test fun spokenYellowWithOuterWhitespaceIsSafe() {
        val actual = event("   yarın saat 13'te basket sarı olsun   ")
        assertEquals(EventPriority.YELLOW, actual.priority)
        assertEquals("Basket", actual.title)
    }
    @Test fun colorInsideTitleIsRetainedWhenNotFinalSelector() {
        assertEquals("Sarı çiçek al", event("yarın saat 13'te sarı çiçek al").title)
    }
    @Test fun multipleFinalPriorityColorsNeedOne() { assertTrue(parser.parse("yarın saat 13'te basket kırmızı turuncu", now) is ParseResult.NeedsInput) }
}
