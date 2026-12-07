package dev.sade.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class GoogleCalendarEventTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private val day = LocalDate.of(2026, 12, 6)
    private fun at(hour: Int) = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun allDayDoesNotOwnEscalationOrNotificationThresholds() {
        val allDay = CalendarEvent(id = "gcal:holiday", title = "Tatil", startEpochMillis = at(0), durationMinutes = 1440, allDay = true)
        val timed = CalendarEvent(id = "local", title = "Toplantı", startEpochMillis = at(13))
        val state = ReminderPolicy.status(listOf(allDay, timed), emptySet(), at(12) + 30 * 60_000L)
        assertEquals("local", state.nearest?.event?.id)
        assertEquals("local", state.alarm?.event?.id)
        assertTrue(ReminderPolicy.notificationStages(allDay, at(0)).isEmpty())
    }

    @Test fun dailyReadoutIncludesAllDayAndEarlierTimedEventsInOrder() {
        val allDay = CalendarEvent(id = "gcal:stay", title = "Otel", startEpochMillis = at(0), durationMinutes = 1440, allDay = true)
        val earlier = CalendarEvent(id = "early", title = "Kahvaltı", startEpochMillis = at(7))
        val sentences = TodayAgendaSpeech.sentences(listOf(earlier, allDay), day, zone)
        assertEquals("Tüm gün. Otel.", sentences[1])
        assertEquals("Saat yedi. Kahvaltı.", sentences[2])
    }

    @Test fun expandedWeeklySourceDoesNotExpandAgain() {
        val external = CalendarEvent(id = "gcal:instance", title = "Ders", startEpochMillis = at(10), sourceWeekly = true)
        assertTrue(external.showsWeeklyRepeat)
        assertFalse(external.repeatWeekly)
        val until = day.plusWeeks(4).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(1, WeeklyRecurrence.occurrencesBetween(external, at(0), until).size)
    }
}
