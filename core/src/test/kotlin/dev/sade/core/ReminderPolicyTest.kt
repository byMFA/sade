package dev.sade.core

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class ReminderPolicyTest {
    private val hour = ReminderPolicy.ONE_HOUR
    private val now = 1_800_000_000_000L
    private fun event(id: String = "plan", lead: Long = hour, duration: Int = 60) =
        CalendarEvent(id = id, title = "Plan $id", startEpochMillis = now + lead, durationMinutes = duration)

    @Test fun emptyAndEndedPlansHaveNoWarningOrBoundary() {
        listOf(emptyList(), listOf(event(lead = -2 * hour))).forEach { events ->
            val status = ReminderPolicy.status(events, emptySet(), now)
            assertNull(status.nearest)
            assertNull(status.occurrenceKey)
            assertNull(status.urgent)
            assertNull(status.alarm)
            assertNull(status.nextBoundaryEpochMillis)
            assertFalse(status.acknowledged)
        }
    }

    @Test fun hourThresholdIsInclusiveAndNotOneMillisecondEarly() {
        val plan = event()
        assertNull(ReminderPolicy.status(listOf(plan), emptySet(), now - 1).urgent)
        val atBoundary = ReminderPolicy.status(listOf(plan), emptySet(), now)
        assertEquals(plan, atBoundary.urgent?.event)
        assertNull(atBoundary.alarm)
    }

    @Test fun halfHourThresholdIsInclusiveAndNotOneMillisecondEarly() {
        val plan = event(lead = ReminderPolicy.HALF_HOUR)
        assertNull(ReminderPolicy.status(listOf(plan), emptySet(), now - 1).alarm)
        assertEquals(plan, ReminderPolicy.status(listOf(plan), emptySet(), now).alarm?.event)
    }

    @Test fun acknowledgingNearestSuppressesBothEscalations() {
        val plan = event(lead = 20 * 60_000L)
        val key = ReminderPolicy.occurrenceKey(plan, plan.startEpochMillis)
        val status = ReminderPolicy.status(listOf(plan), setOf(key), now)
        assertEquals(plan, status.nearest?.event)
        assertEquals(key, status.occurrenceKey)
        assertTrue(status.acknowledged)
        assertNull(status.urgent)
        assertNull(status.alarm)
    }

    @Test fun changingOnlyTheDisplayColorKeepsAnAcknowledgedReminderQuiet() {
        val plan = event(lead = 20 * 60_000L).copy(priority = EventPriority.RED)
        val key = ReminderPolicy.occurrenceKey(plan, plan.startEpochMillis)
        val recolored = plan.copy(colorArgb = 0xFF3598DB.toInt())
        val status = ReminderPolicy.status(listOf(recolored), setOf(key), now)
        assertTrue(status.acknowledged)
        assertNull(status.alarm)
    }

    @Test fun acknowledgingNearestDoesNotPromoteAnotherUnacknowledgedPlan() {
        val first = event("first", 10 * 60_000L)
        val next = event("next", 20 * 60_000L)
        val status = ReminderPolicy.status(listOf(next, first), setOf(ReminderPolicy.occurrenceKey(first, first.startEpochMillis)), now)
        assertEquals(first, status.nearest?.event)
        assertNull(status.urgent)
        assertNull(status.alarm)
    }

    @Test fun anAcknowledgmentForAnotherPlanCannotSilenceTheNearest() {
        val first = event("first", 10 * 60_000L)
        val next = event("next", 20 * 60_000L)
        val status = ReminderPolicy.status(listOf(first, next), setOf(ReminderPolicy.occurrenceKey(next, next.startEpochMillis)), now)
        assertEquals(first, status.alarm?.event)
        assertFalse(status.acknowledged)
    }

    @Test fun insertingAnEarlierPlanImmediatelyChangesTheWarningOwner() {
        val original = event("original", 20 * 60_000L)
        val acknowledged = setOf(ReminderPolicy.occurrenceKey(original, original.startEpochMillis))
        val earlier = event("inserted", 5 * 60_000L)
        assertEquals(earlier, ReminderPolicy.status(listOf(original, earlier), acknowledged, now).alarm?.event)
    }

    @Test fun ongoingNearestOwnsWarningUntilItsExclusiveEnd() {
        val ongoing = event("ongoing", -10 * 60_000L)
        val next = event("next", 20 * 60_000L)
        val beforeEnd = ReminderPolicy.status(listOf(next, ongoing), emptySet(), now)
        assertEquals(ongoing, beforeEnd.alarm?.event)
        assertEquals(now + 50 * 60_000L, beforeEnd.nextBoundaryEpochMillis)
        val afterEnd = ReminderPolicy.status(listOf(next, ongoing), emptySet(), now + 50 * 60_000L)
        assertEquals(next, afterEnd.alarm?.event)
    }

    @Test fun acknowledgedOngoingPlanRetainsOwnershipUntilEnd() {
        val ongoing = event("ongoing", -10 * 60_000L)
        val next = event("next", 20 * 60_000L)
        val status = ReminderPolicy.status(listOf(next, ongoing), setOf(ReminderPolicy.occurrenceKey(ongoing, ongoing.startEpochMillis)), now)
        assertEquals(ongoing, status.nearest?.event)
        assertNull(status.alarm)
        assertEquals(now + 50 * 60_000L, status.nextBoundaryEpochMillis)
    }

    @Test fun exactEndExpiresAOneOffAndSelectsNext() {
        val first = event("first", -hour)
        val second = event("second", 10 * 60_000L)
        assertEquals(second, ReminderPolicy.status(listOf(first, second), emptySet(), now).nearest?.event)
    }

    @Test fun nextBoundaryAdvancesStrictlyPastEveryThreshold() {
        val plan = event(lead = 4 * hour)
        val expected = listOf(now + hour, now + 3 * hour, now + 3 * hour + ReminderPolicy.HALF_HOUR,
            now + 4 * hour, now + 5 * hour)
        var clock = now
        expected.forEach { boundary ->
            assertEquals(boundary, ReminderPolicy.status(listOf(plan), emptySet(), clock).nextBoundaryEpochMillis)
            clock = boundary
        }
        assertNull(ReminderPolicy.status(listOf(plan), emptySet(), clock).nextBoundaryEpochMillis)
    }

    @Test fun simultaneousPlansHaveDeterministicOwnership() {
        val b = event("b", 10 * 60_000L)
        val a = b.copy(id = "a")
        assertEquals(a, ReminderPolicy.status(listOf(b, a), emptySet(), now).alarm?.event)
    }

    @Test fun unchangedPlanHasStableKeyAcrossInstancesOfItsObject() {
        val plan = event()
        assertEquals(ReminderPolicy.occurrenceKey(plan, plan.startEpochMillis),
            ReminderPolicy.occurrenceKey(plan.copy(), plan.startEpochMillis))
    }

    @Test fun editingAnyRelevantFieldInvalidatesAcknowledgment() {
        val plan = event()
        val originalKey = ReminderPolicy.occurrenceKey(plan, plan.startEpochMillis)
        listOf(plan.copy(id = "different"), plan.copy(title = "Different plan"),
            plan.copy(note = "Changed address"), plan.copy(durationMinutes = 90),
            plan.copy(startEpochMillis = plan.startEpochMillis + 1), plan.copy(repeatWeekly = true),
            plan.copy(repeatZoneId = "Europe/Istanbul")).forEach { changed ->
            assertNotEquals(originalKey, ReminderPolicy.occurrenceKey(changed, changed.startEpochMillis))
        }
    }

    @Test fun keyFieldsCannotCollideThroughSeparators() {
        val a = event("a:b").copy(title = "c")
        val b = a.copy(id = "a", title = "b:c")
        assertNotEquals(ReminderPolicy.occurrenceKey(a, a.startEpochMillis), ReminderPolicy.occurrenceKey(b, b.startEpochMillis))
    }

    @Test fun aWeeklyAcknowledgmentNeverCarriesIntoTheFollowingWeek() {
        val zone = ZoneId.of("Europe/Istanbul")
        val start = ZonedDateTime.of(2026, 12, 5, 13, 0, 0, 0, zone).toInstant().toEpochMilli()
        val plan = event().copy(startEpochMillis = start, repeatWeekly = true, repeatZoneId = zone.id)
        val oldKey = ReminderPolicy.occurrenceKey(plan, start)
        val next = start + 7 * 24 * hour
        val status = ReminderPolicy.status(listOf(plan), setOf(oldKey), next - ReminderPolicy.HALF_HOUR)
        assertEquals(next, status.nearest?.startEpochMillis)
        assertFalse(status.acknowledged)
        assertNotEquals(oldKey, status.occurrenceKey)
        assertNotNull(status.alarm)
    }

    @Test fun weeklyReminderTimesRespectActualOccurrenceAcrossDst() {
        val zone = ZoneId.of("Europe/Berlin")
        val anchor = ZonedDateTime.of(2026, 3, 22, 9, 0, 0, 0, zone)
        val plan = event().copy(startEpochMillis = anchor.toInstant().toEpochMilli(), repeatWeekly = true, repeatZoneId = zone.id)
        val next = anchor.plusWeeks(1).toInstant().toEpochMilli()
        val moments = ReminderPolicy.notificationStages(plan, next)
        assertEquals(listOf(next - 3 * hour, next - hour), moments.map { it.dueEpochMillis })
        assertEquals(167 * hour, next - plan.startEpochMillis)
        assertEquals(next, ReminderPolicy.status(listOf(plan), emptySet(), next - hour).urgent?.startEpochMillis)
    }

    @Test fun notificationStagesUseTheRequestedThreeAndOneHourLeads() {
        val plan = event(lead = 4 * hour)
        val moments = ReminderPolicy.notificationStages(plan, plan.startEpochMillis)
        assertEquals(listOf(ReminderStage.THREE_HOURS, ReminderStage.ONE_HOUR), moments.map { it.stage })
        assertEquals(listOf(now + hour, now + 3 * hour), moments.map { it.dueEpochMillis })
    }

    @Test fun staleMovedOccurrenceCannotGenerateNotificationStages() {
        val plan = event()
        assertTrue(ReminderPolicy.notificationStages(plan.copy(startEpochMillis = plan.startEpochMillis + hour), plan.startEpochMillis).isEmpty())
    }

    @Test fun leadSubtractionCannotWrapAtTheBeginningOfTheEpochRange() {
        val plan = event().copy(startEpochMillis = Long.MIN_VALUE + 1)
        assertTrue(ReminderPolicy.notificationStages(plan, plan.startEpochMillis).all { it.dueEpochMillis == Long.MIN_VALUE })
        val status = ReminderPolicy.status(listOf(plan), emptySet(), Long.MIN_VALUE)
        assertNotNull(status.alarm)
        assertEquals(Long.MIN_VALUE + 1, status.nextBoundaryEpochMillis)
    }

    @Test fun endOfEpochDoesNotInventAnAlarmAfterTheOccurrenceEnds() {
        val plan = event().copy(startEpochMillis = Long.MAX_VALUE - 1)
        assertNotNull(ReminderPolicy.status(listOf(plan), emptySet(), Long.MAX_VALUE - 2).alarm)
        assertNull(ReminderPolicy.status(listOf(plan), emptySet(), Long.MAX_VALUE).nearest)
    }
}
