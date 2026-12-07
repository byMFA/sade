package dev.sade.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class PrayerCommandParserTest {
    private val parser = PrayerCommandParser()
    private val zone = ZoneId.of("Europe/Istanbul")
    private val now = ZonedDateTime.of(2026, 12, 7, 10, 0, 0, 0, zone)
    private fun request(command: String): PrayerCommandResult.Request {
        val value = parser.parse(command, now)
        assertTrue("$command: $value", value is PrayerCommandResult.Request)
        return value as PrayerCommandResult.Request
    }
    private fun failure(command: String) = assertTrue(command, parser.parse(command, now) is PrayerCommandResult.NeedsInput)

    @Test fun allFivePrayerNamesMapWithoutMixingEveningPeriod() {
        mapOf("sabah" to Prayer.SABAH, "öğle" to Prayer.OGLE, "ikindi" to Prayer.IKINDI, "akşam" to Prayer.AKSAM, "yatsı" to Prayer.YATSI).forEach { (name, expected) ->
            val actual = request("$name namazından sonra basket antrenmanı takvime ekle")
            assertEquals(expected, actual.prayer)
            assertEquals("Basket antrenmanı", actual.title)
            assertEquals(15, actual.offsetMinutes)
            assertEquals(now.toLocalDate(), actual.date)
            assertFalse(actual.explicitDate)
        }
    }
    @Test fun explicitTomorrowKeepsItsDay() {
        val actual = request("yarın ikindi namazından sonra yürüyüş ekle")
        assertEquals(LocalDate.of(2026, 12, 8), actual.date)
        assertTrue(actual.explicitDate)
    }
    @Test fun exactCalendarDateSharedWithNormalGrammar() {
        val actual = request("12 Aralık 2026 yatsı namazından sonra ders ekle")
        assertEquals(LocalDate.of(2026, 12, 12), actual.date)
    }
    @Test fun numericCalendarDateSharedWithNormalGrammar() {
        assertEquals(LocalDate.of(2026, 12, 12), request("12.12.2026 yatsı namazından sonra ders ekle").date)
    }
    @Test fun nextWeekdaySharedWithNormalGrammar() {
        assertEquals(LocalDate.of(2026, 12, 11), request("cuma öğle namazından sonra ders ekle").date)
    }
    @Test fun explicitMinuteOffsetIsNotAnEventDuration() {
        val actual = request("yarın ikindi namazından 30 dakika sonra 90 dakikalık basket ekle")
        assertEquals(30, actual.offsetMinutes)
        assertEquals(90, actual.durationMinutes)
        assertEquals("Basket", actual.title)
    }
    @Test fun spokenHourOffsetWorks() { assertEquals(120, request("yarın öğle namazından iki saat sonra ders ekle").offsetMinutes) }
    @Test fun beforeIsNegative() { assertEquals(-20, request("yarın akşam namazından yirmi dakika önce yemek ekle").offsetMinutes) }
    @Test fun defaultBeforeIsFifteenMinutes() { assertEquals(-15, request("yarın yatsı namazından önce ders ekle").offsetMinutes) }
    @Test fun inflectedPrayerNameWithoutNamazWorks() { assertEquals(Prayer.IKINDI, request("ikindiden sonra ders ekle").prayer) }
    @Test fun ezanAliasWorks() { assertEquals(Prayer.SABAH, request("yarın sabah ezanından sonra yürüyüş ekle").prayer) }
    @Test fun titleKeepsEveningWord() { assertEquals("Akşam yemeği", request("yarın ikindi namazından sonra akşam yemeği ekle").title) }
    @Test fun noPrayerCommandFallsThroughToNormalParser() { assertEquals(PrayerCommandResult.NotPrayer, parser.parse("yarın akşam 6'da basket", now)) }
    @Test fun unqualifiedPrayerNeedsName() { failure("yarın namazdan sonra ders ekle") }
    @Test fun ambiguousTwoPrayersNeedOne() { failure("yarın öğle namazından sonra veya ikindi namazından sonra ders ekle") }
    @Test fun twoDatesNeedOne() { failure("yarın bugün ikindi namazından sonra ders ekle") }
    @Test fun absoluteTimeCannotOverridePrayer() { failure("yarın ikindi namazından sonra saat 18'de basket ekle") }
    @Test fun numericClockCannotOverridePrayer() { failure("yarın ikindi namazından sonra 18.00 basket ekle") }
    @Test fun periodClockCannotOverridePrayer() { failure("yarın ikindi namazından sonra akşam 6 basket ekle") }
    @Test fun invalidDateIsRejected() { failure("31 Şubat 2027 ikindi namazından sonra ders ekle") }
    @Test fun missingTitleIsRejected() { failure("yarın ikindi namazından sonra takvime ekle") }
    @Test fun hugeOffsetNeverOverflows() { failure("yarın ikindi namazından 9223372036854775807 saat sonra ders ekle") }
    @Test fun offsetMoreThanOneDayIsRejected() { failure("yarın ikindi namazından 25 saat sonra ders ekle") }
    @Test fun recurrenceIsNotSilentlyDropped() { failure("her cuma ikindi namazından sonra ders ekle") }
    @Test fun deleteNeverCreatesPrayerPlan() { failure("yarın ikindi namazından sonra ders sil") }
    @Test fun publishedCityTimeAndOffsetResolveToActualInstant() {
        val request = request("yarın ikindi namazından 20 dakika sonra ders ekle")
        val result = request.resolve(LocalTime.of(15, 19), zone, now) as ParseResult.Success
        assertEquals(ZonedDateTime.of(2026, 12, 8, 15, 39, 0, 0, zone).toInstant().toEpochMilli(), result.event.startEpochMillis)
    }
    @Test fun offsetCanCrossLocalMidnight() {
        val request = request("yarın yatsı namazından 5 saat sonra ders ekle")
        val result = request.resolve(LocalTime.of(20, 0), zone, now) as ParseResult.Success
        assertEquals(ZonedDateTime.of(2026, 12, 9, 1, 0, 0, 0, zone).toInstant().toEpochMilli(), result.event.startEpochMillis)
    }
    @Test fun explicitTodayPastIsNeverSilentlyMovedToTomorrow() {
        val actual = request("bugün sabah namazından sonra koşu ekle")
        assertTrue(actual.explicitDate)
        assertTrue(actual.resolve(LocalTime.of(6, 10), zone, now) is ParseResult.NeedsInput)
    }
    @Test fun omittedTodayCanBeResolvedByCallerWithTomorrowsPublishedTime() {
        val actual = request("sabah namazından sonra koşu ekle")
        assertFalse(actual.explicitDate)
        assertTrue(actual.resolve(LocalTime.of(6, 10), zone, now) is ParseResult.NeedsInput)
        val result = actual.copy(date = actual.date.plusDays(1)).resolve(LocalTime.of(6, 11), zone, now) as ParseResult.Success
        assertEquals(ZonedDateTime.of(2026, 12, 8, 6, 26, 0, 0, zone).toInstant().toEpochMilli(), result.event.startEpochMillis)
    }
    @Test fun cityTimezoneDeterminesCalendarTime() {
        val otherZone = ZoneId.of("Asia/Tokyo")
        val actual = request("yarın öğle namazından sonra yemek ekle")
        val result = actual.resolve(LocalTime.of(12, 3), otherZone, now) as ParseResult.Success
        assertEquals(actual.date.atTime(12, 18).atZone(otherZone).toInstant().toEpochMilli(), result.event.startEpochMillis)
    }
    @Test fun nonExistentDstTimeRequiresDifferentTime() {
        val actual = request("14 Mart 2027 sabah namazından 0 dakika sonra ders ekle")
        assertTrue(actual.resolve(LocalTime.of(2, 30), ZoneId.of("America/New_York"), now) is ParseResult.NeedsInput)
    }

    @Test fun prayerCommandPrioritySurvivesResolution() {
        val actual = request("yarın ikindi namazından sonra basket ekle kırmızı")
        assertEquals(EventPriority.RED, actual.priority)
        val result = actual.resolve(LocalTime.of(15, 20), zone, now) as ParseResult.Success
        assertEquals(EventPriority.RED, result.event.priority)
        assertEquals("Basket", result.event.title)
    }
    @Test fun sunriseAtTimeNeedsNoInventedEventTitleOrOffset() {
        val actual = request("güneş vaktinde hatırlat")
        assertEquals(Prayer.GUNES, actual.prayer)
        assertEquals(0, actual.offsetMinutes)
        assertEquals("Güneş doğuşu", actual.title)
        assertFalse(actual.explicitDate)
    }
    @Test fun sunriseInflectionsUseThePublishedSunrise() {
        listOf("güneş doğuşunda", "güneşin doğuşunda", "güneş doğarken", "gün doğumunda", "gündoğumunda").forEach { phrase ->
            val actual = request("yarın $phrase hatırlat")
            assertEquals(phrase, Prayer.GUNES, actual.prayer)
            assertEquals(phrase, 0, actual.offsetMinutes)
            assertEquals(LocalDate.of(2026, 12, 8), actual.date)
        }
    }
    @Test fun sunriseBeforeAndAfterKeepExplicitOffsets() {
        assertEquals(-10, request("güneş doğuşundan 10 dakika önce fotoğraf çekmeyi hatırlat").offsetMinutes)
        assertEquals(20, request("güneşin doğuşundan yirmi dakika sonra yürüyüş ekle").offsetMinutes)
        assertEquals(15, request("güneşten sonra yürüyüş ekle").offsetMinutes)
    }
    @Test fun sunriseNamedPlanRetainsPriorityAndTitle() {
        val actual = request("yarın güneş vaktinde yürüyüş ekle kırmızı")
        assertEquals("Yürüyüş", actual.title)
        assertEquals(EventPriority.RED, actual.priority)
        val result = actual.resolve(LocalTime.of(8, 8), zone, now) as ParseResult.Success
        assertEquals(actual.date.atTime(8, 8).atZone(zone).toInstant().toEpochMilli(), result.event.startEpochMillis)
        assertEquals(EventPriority.RED, result.event.priority)
    }
    @Test fun exactPrayerTimeAlsoHasZeroOffset() {
        assertEquals(0, request("yarın ikindi vaktinde ders ekle").offsetMinutes)
        assertEquals("İkindi vakti", request("ikindi vaktinde hatırlat").title)
    }
    @Test fun ordinarySunriseWordInTitleFallsThrough() {
        assertEquals(PrayerCommandResult.NotPrayer, parser.parse("yarın saat 9'da güneş fotoğrafı çek", now))
    }
    @Test fun sunriseAndPrayerTogetherCannotCreateOneAmbiguousEvent() {
        failure("yarın güneş vaktinde veya ikindiden sonra fotoğraf ekle")
    }
    @Test fun explicitPastSunriseCannotMoveItselfToTomorrow() {
        val actual = request("bugün güneş vaktinde hatırlat")
        assertTrue(actual.explicitDate)
        assertTrue(actual.resolve(LocalTime.of(8, 7), zone, now) is ParseResult.NeedsInput)
    }

}
