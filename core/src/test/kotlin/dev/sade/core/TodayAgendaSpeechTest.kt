package dev.sade.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TodayAgendaSpeechTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private val day = LocalDate.of(2026, 12, 5)
    private fun event(name: String, date: LocalDate = day, hour: Int = 13, minute: Int = 0, weekly: Boolean = false) =
        CalendarEvent(title = name, startEpochMillis = date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli(),
            repeatWeekly = weekly, repeatZoneId = zone.id)

    @Test fun emptyDayHasAnExplicitSpokenMessage() {
        assertEquals(listOf("Bugün takviminde plan yok."), TodayAgendaSpeech.sentences(emptyList(), day, zone))
    }
    @Test fun includesEarlierTodayInChronologicalOrderAndSpeaksTurkishClock() {
        val result = TodayAgendaSpeech.sentences(listOf(event("Basket"), event("Kahvaltı", hour = 7, minute = 30)), day, zone)
        assertEquals(listOf("Bugün takviminde 2 plan var.", "Saat yedi otuz. Kahvaltı.", "Saat on üç. Basket."), result)
    }
    @Test fun midnightBoundaryExcludesTomorrowAndYesterday() {
        val result = TodayAgendaSpeech.sentences(listOf(event("Dün", day.minusDays(1)), event("Bugün", hour = 0), event("Yarın", day.plusDays(1), 0)), day, zone)
        assertEquals(2, result.size); assertTrue(result[1].contains("Bugün"))
    }
    @Test fun weeklyPlanUsesTodaysInstanceAndDoesNotDuplicateSavedIds() {
        val weekly = event("Tekrar", day.minusWeeks(4), weekly = true)
        val result = TodayAgendaSpeech.sentences(listOf(weekly, weekly), day, zone)
        assertEquals(listOf("Bugün takviminde 1 plan var.", "Saat on üç. Tekrar."), result)
    }
    @Test fun displayTimezoneDeterminesTheDay() {
        val lateUtc = CalendarEvent(title = "Gece", startEpochMillis = day.minusDays(1).atTime(23, 0).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli())
        assertTrue(TodayAgendaSpeech.sentences(listOf(lateUtc), day, zone)[1].startsWith("Saat iki."))
    }
    @Test fun chunksHonorTheEngineLimitAndPreserveEmoji() {
        val result = TodayAgendaSpeech.chunks(listOf("abc😀def uzun plan başlığı"), 4)
        assertTrue(result.all { it.length <= 4 && it.isNotBlank() })
        assertTrue(result.none { Character.isLowSurrogate(it.first()) || Character.isHighSurrogate(it.last()) })
        assertEquals("abc😀defuzunplanbaşlığı", result.joinToString("").replace(" ", ""))
    }
}
