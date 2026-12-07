package dev.sade.core

import org.junit.Assert.*
import org.junit.Test

class CompanionRemindersTest {
    private val start = 1_800_000_000_000L
    private fun event(id: String = "one", offset: Long = 0, note: String = "full private note") = CalendarEvent(
        id = id, title = "Plan $id", startEpochMillis = start + offset, durationMinutes = 60, note = note)
    private fun snapshot(events: List<CalendarEvent>, ack: Set<String> = emptySet(), now: Long = start - ReminderPolicy.THREE_HOURS) =
        CompanionReminderPolicy.project(events, ack, "phone", 1, now)

    @Test fun wireKeysAreComputedBeforeTrimmedWatchCopies() {
        val original = event()
        val wire = snapshot(listOf(original)).occurrences.single()
        assertEquals(ReminderPolicy.occurrenceKey(original, start), wire.key)
        assertNotEquals(ReminderPolicy.occurrenceKey(original.copy(note = ""), start), wire.key)
    }

    @Test fun watchThresholdsMatchPhoneAtThreeHourOneHourAndHalfHour() {
        val events = listOf(event())
        val wire = snapshot(events)
        listOf(ReminderPolicy.THREE_HOURS, ReminderPolicy.ONE_HOUR, ReminderPolicy.HALF_HOUR).forEach { lead ->
            val now = start - lead
            val phone = ReminderPolicy.status(events, emptySet(), now)
            val watch = CompanionReminderPolicy.status(wire, nowEpochMillis = now)
            assertEquals(phone.urgent != null, watch.urgent != null)
            assertEquals(phone.alarm != null, watch.alarm != null)
            assertEquals(phone.occurrenceKey, watch.nearest?.key)
        }
        assertEquals(2, CompanionReminderPolicy.notificationStages(wire.occurrences.single()).size)
    }

    @Test fun awareNearestDoesNotPromoteAnotherSimultaneousAlarm() {
        val events = listOf(event(), event("two", 5 * 60_000L))
        val wire = snapshot(events)
        val first = wire.occurrences.first().key
        val state = CompanionReminderPolicy.status(wire, setOf(first), start - ReminderPolicy.HALF_HOUR)
        assertEquals(first, state.nearest?.key)
        assertTrue(state.acknowledged)
        assertNull(state.alarm)
        assertNull(state.urgent)
    }

    @Test fun equalStartsRetainPhoneSourceIdOrdering() {
        val events = listOf(event("z"), event("a"))
        val wire = snapshot(events)
        assertEquals(ReminderPolicy.status(events, emptySet(), start - 1000).occurrenceKey,
            CompanionReminderPolicy.status(wire, nowEpochMillis = start - 1000).nearest?.key)
    }

    @Test fun allDayExcludedAndAcksOutsideSnapshotDiscarded() {
        val events = listOf(event(), event("day").copy(allDay = true))
        val key = ReminderPolicy.occurrenceKey(events.first(), start)
        val wire = snapshot(events, setOf(key, "obsolete"))
        assertEquals(1, wire.occurrences.size)
        assertEquals(setOf(key), wire.acknowledgedKeys)
    }

    @Test fun expiredNearestHandsOverToNextEvenWhileOffline() {
        val wire = snapshot(listOf(event(), event("later", 2 * 60 * 60_000L)))
        val state = CompanionReminderPolicy.status(wire, nowEpochMillis = start + 60 * 60_000L)
        assertEquals("Plan later", state.nearest?.title)
        assertNotNull(state.urgent)
        assertNull(state.alarm)
    }

    @Test fun weeklyOccurrenceGetsUniqueAuthoritativeToken() {
        val source = event().copy(repeatWeekly = true, repeatZoneId = "Europe/Istanbul")
        val wire = snapshot(listOf(source))
        assertTrue(wire.occurrences.size > 1)
        assertEquals(wire.occurrences.size, wire.occurrences.map { it.key }.distinct().size)
    }
}
