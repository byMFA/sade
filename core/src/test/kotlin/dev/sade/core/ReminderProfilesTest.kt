package dev.sade.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class ReminderProfilesTest {
    private val minute = 60_000L
    private val start = 1_800_000_000_000L
    private val end = start + 60 * minute
    private fun profile(vararg rules: ReminderRule) = ReminderProfile(EventPriority.RED, rules.toList())
    private fun notice(id: String = "notice", lead: Int = 73, repeat: Int = 0) = ReminderRule(id, ReminderKind.NOTIFICATION, lead, repeat)
    private fun alarm(id: String = "alarm", lead: Int = 30, repeat: Int = 0) = ReminderRule(id, ReminderKind.ALARM, lead, repeat)
    @Test fun fourDefaultProfilesRetainLegacyThreeThresholds() {
        assertEquals(EventPriority.entries.toSet(), ReminderProfiles.defaults().map { it.priority }.toSet())
        ReminderProfiles.defaults().forEach { p ->
            assertEquals(listOf(180, 60, 30), p.rules.map { it.minutesBefore })
            assertEquals(listOf(ReminderKind.NOTIFICATION, ReminderKind.NOTIFICATION, ReminderKind.ALARM), p.rules.map { it.kind })
            assertTrue(p.rules.all { it.repeatMinutes == 0 })
        }
    }
    @Test fun emptyRulesAreValidAndDoNotCreateAlarms() {
        val p = profile()
        assertTrue(ProfileReminderPolicy.notificationMomentsAt(start, p, start - minute).isEmpty())
        assertNull(ProfileReminderPolicy.alarmWindowAt(start, end, p, start - minute))
        assertNull(ProfileReminderPolicy.nextAlarmEpoch(start, end, p, start - minute))
    }
    @Test fun nonUniformUserLeadsHaveExactFutureCheckpoints() {
        val p = profile(notice("a", 173), notice("b", 42), alarm("c", 7))
        assertEquals(start - 173 * minute, ProfileReminderPolicy.nextNotificationEpoch(start, p, start - 200 * minute))
        assertEquals(start - 42 * minute, ProfileReminderPolicy.nextNotificationEpoch(start, p, start - 173 * minute))
        assertEquals(start - 7 * minute, ProfileReminderPolicy.nextAlarmEpoch(start, end, p, start - 100 * minute))
    }
    @Test fun notificationGraceDoesNotDiscardLateBeforeStartNotification() {
        val p = profile(notice(lead = 60))
        val latest = ProfileReminderPolicy.notificationMomentsAt(start, p, start - 58 * minute).single()
        assertEquals(start - 60 * minute, latest.dueEpochMillis)
    }
    @Test fun repeatedNotificationReturnsOneLatestSlotPerRuleInsteadOfBacklog() {
        val p = profile(notice(lead = 100, repeat = 7))
        val slots = ProfileReminderPolicy.notificationMomentsAt(start, p, start - 41 * minute)
        assertEquals(1, slots.size)
        assertEquals(start - 44 * minute, slots.single().dueEpochMillis)
        assertEquals(start - 37 * minute, ProfileReminderPolicy.nextNotificationEpoch(start, p, start - 41 * minute))
    }
    @Test fun notificationSlotsNeverLookAheadAndStopRepeatingAtStart() {
        val p = profile(notice(lead = 10, repeat = 3))
        assertEquals(start - minute, ProfileReminderPolicy.notificationMomentsAt(start, p, start).single().dueEpochMillis)
        assertNull(ProfileReminderPolicy.nextNotificationEpoch(start, p, start))
        assertTrue(ProfileReminderPolicy.notificationMomentsAt(start, p, start + 30_000).isEmpty())
    }
    @Test fun zeroLeadNotificationHasSmallDeliveryGraceAtStart() {
        val p = profile(notice(lead = 0))
        assertEquals(start, ProfileReminderPolicy.notificationMomentsAt(start, p, start + 500).single().dueEpochMillis)
        assertTrue(ProfileReminderPolicy.notificationMomentsAt(start, p, start - 1).isEmpty())
    }
    @Test fun sameOffsetDifferentKindsRemainDistinct() {
        val p = profile(notice("same", 30), alarm("same", 30))
        val normalized = ReminderProfiles.normalize(p)
        assertEquals(2, normalized.rules.map { it.id }.distinct().size)
        assertEquals(1, ProfileReminderPolicy.notificationMomentsAt(start, normalized, start - 30 * minute).size)
        assertNotNull(ProfileReminderPolicy.alarmWindowAt(start, end, normalized, start - 30 * minute))
    }
    @Test fun changingRuleLeadOrRepeatCannotReuseDeliveredToken() {
        val original = notice(lead = 60)
        val first = ReminderMoment(original, start - 60 * minute).token
        assertNotEquals(first, ReminderMoment(original.copy(minutesBefore = 45), start - 45 * minute).token)
        assertNotEquals(first, ReminderMoment(original.copy(repeatMinutes = 5), start - 60 * minute).token)
        assertNotEquals(first, ReminderMoment(original.copy(kind = ReminderKind.ALARM), start - 60 * minute).token)
        assertFalse(first.contains('|'))
    }
    @Test fun defaultAlarmRemainsContinuousUntilEnd() {
        val p = profile(alarm())
        assertNull(ProfileReminderPolicy.alarmWindowAt(start, end, p, start - 30 * minute - 1))
        assertEquals(end, ProfileReminderPolicy.alarmWindowAt(start, end, p, start - 30 * minute)!!.untilEpochMillis)
        assertNotNull(ProfileReminderPolicy.alarmWindowAt(start, end, p, start + minute))
        assertNull(ProfileReminderPolicy.alarmWindowAt(start, end, p, end))
    }
    @Test fun repeatedAlarmIsThirtySecondBurstWithQuietGapAndNextNativeDeadline() {
        val p = profile(alarm(repeat = 5))
        val first = start - 30 * minute
        assertNotNull(ProfileReminderPolicy.alarmWindowAt(start, end, p, first))
        assertNotNull(ProfileReminderPolicy.alarmWindowAt(start, end, p, first + 29_999))
        assertNull(ProfileReminderPolicy.alarmWindowAt(start, end, p, first + 30_000))
        assertEquals(first + 5 * minute, ProfileReminderPolicy.nextAlarmEpoch(start, end, p, first + 30_000))
        assertEquals(first + 30_000, ProfileReminderPolicy.nextBoundaryEpoch(start, end, p, first))
    }
    @Test fun missedBurstDoesNotStartLateOrPromoteNextSlotEarly() {
        val p = profile(alarm(repeat = 7))
        val first = start - 30 * minute
        assertNull(ProfileReminderPolicy.alarmWindowAt(start, end, p, first + 31_000))
        assertEquals(first + 7 * minute, ProfileReminderPolicy.nextAlarmEpoch(start, end, p, first + 31_000))
    }
    @Test fun repeatsStopAtEventStartButLastBurstCanFinish() {
        val p = profile(alarm(lead = 10, repeat = 5))
        assertNotNull(ProfileReminderPolicy.alarmWindowAt(start, end, p, start + 10_000))
        assertNull(ProfileReminderPolicy.alarmWindowAt(start, end, p, start + 30_000))
        assertNull(ProfileReminderPolicy.nextAlarmEpoch(start, end, p, start))
    }
    @Test fun strongestPriorityWinsOnlyForIdenticalStarts() {
        fun event(id: String, priority: EventPriority, epoch: Long = start) = CalendarEvent(id, id, epoch, priority = priority)
        val red = event("z", EventPriority.RED)
        val yellow = event("a", EventPriority.YELLOW)
        assertEquals(red, ReminderPolicy.status(listOf(yellow, red), emptySet(), start - minute).nearest?.event)
        val earlier = yellow.copy(startEpochMillis = start - minute)
        assertEquals(earlier, ReminderPolicy.status(listOf(red, earlier), emptySet(), start - 2 * minute).nearest?.event)
    }
    @Test fun acknowledgeStillHoldsNearestAndSuppressesEveryAlarmRule() {
        val first = CalendarEvent("first", "First", start, priority = EventPriority.RED)
        val second = first.copy(id = "second", startEpochMillis = start + minute)
        val p = profile(alarm("a", 120), alarm("b", 60, 5))
        val key = ReminderPolicy.occurrenceKey(first, start)
        val state = ReminderPolicy.status(listOf(first, second), setOf(key), start - 60 * minute, listOf(p))
        assertEquals(first, state.nearest?.event)
        assertTrue(state.acknowledged)
        assertNull(state.alarm)
    }
    @Test fun profileSettingsDoNotInvalidateAwarenessButPriorityEditDoes() {
        val event = CalendarEvent("legacy", "Plan", start)
        assertEquals(ReminderPolicy.occurrenceKey(event, start), ReminderPolicy.occurrenceKey(event.copy(priority = EventPriority.DEFAULT), start))
        assertNotEquals(ReminderPolicy.occurrenceKey(event, start), ReminderPolicy.occurrenceKey(event.copy(priority = EventPriority.RED), start))
    }
    @Test fun defaultKeyMatchesLegacyByteLayoutExactly() {
        val event = CalendarEvent("legacy", "Plan", start)
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            fun text(value: String) { out.writeInt(value.length); out.writeChars(value) }
            text("sade-reminder-v1"); text(event.id); text(event.title); out.writeLong(event.startEpochMillis); out.writeInt(event.durationMinutes)
            text(event.note); out.writeBoolean(event.repeatWeekly); text(event.repeatZoneId); out.writeLong(start)
        }
        val expected = "v1:" + MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(expected, ReminderPolicy.occurrenceKey(event, start))
    }
    @Test fun normalizationBoundsUntrustedWireAndRepairsDuplicateIdsIdempotently() {
        val raw = profile(notice("same|bad", -4, -8), alarm("same|bad", Int.MAX_VALUE, Int.MAX_VALUE))
        val normalized = ReminderProfiles.normalize(raw)
        assertEquals(2, normalized.rules.map { it.id }.distinct().size)
        assertTrue(normalized.rules.none { it.id.contains('|') })
        assertEquals(0, normalized.rules.first().minutesBefore)
        assertEquals(ReminderProfiles.MAX_MINUTES, normalized.rules.last().minutesBefore)
        assertEquals(normalized, ReminderProfiles.normalize(normalized))
        assertEquals(ReminderProfiles.MAX_RULES, ReminderProfiles.normalize(profile(*Array(200) { notice("n$it") })).rules.size)
    }
    @Test fun companionAndPhoneUseSameEditedProfileAndPriority() {
        val event = CalendarEvent("red", "Plan", start, priority = EventPriority.RED)
        val profiles = listOf(profile(alarm(lead = 11, repeat = 2)).copy(urgentBeforeMinutes = 17))
        val snapshot = CompanionReminderPolicy.project(listOf(event), emptySet(), "phone", 1, start - 30 * minute, profiles = profiles)
        listOf(start - 18 * minute, start - 17 * minute, start - 11 * minute, start - 11 * minute + 30_000).forEach { now ->
            val phone = ReminderPolicy.status(listOf(event), emptySet(), now, profiles)
            val watch = CompanionReminderPolicy.status(snapshot, nowEpochMillis = now)
            assertEquals(phone.urgent != null, watch.urgent != null)
            assertEquals(phone.alarm != null, watch.alarm != null)
            assertEquals(phone.nextBoundaryEpochMillis, watch.nextBoundaryEpochMillis)
        }
    }

    @Test fun differentPlanColorsUseIndependentTimingOnPhoneAndWatch() {
        val blue = 0xFF2666B0.toInt()
        val green = 0xFF208455.toInt()
        val profiles = listOf(
            ReminderProfile(EventPriority.DEFAULT, listOf(alarm(lead = 30)), colorArgb = blue),
            ReminderProfile(EventPriority.DEFAULT, listOf(alarm(lead = 5)), colorArgb = green)
        )
        val now = start - 12 * minute
        for ((color, alarmExpected) in listOf(blue to true, green to false)) {
            val event = CalendarEvent("colored-plan", "Plan", start, colorArgb = color)
            val snapshot = CompanionReminderPolicy.project(listOf(event), emptySet(), "phone", 1, now, profiles = profiles)
            assertEquals(color, snapshot.occurrences.single().colorArgb)
            val phone = ReminderPolicy.status(listOf(event), emptySet(), now, profiles)
            val watch = CompanionReminderPolicy.status(snapshot, nowEpochMillis = now)
            assertEquals(alarmExpected, phone.alarm != null)
            assertEquals(alarmExpected, watch.alarm != null)
            assertEquals(phone.nextBoundaryEpochMillis, watch.nextBoundaryEpochMillis)
        }
    }

    @Test fun legacyRulesAreInheritedOnlyByTheirFormerPriorityOrExactSwatch() {
        val historical = ReminderProfile(EventPriority.RED, listOf(alarm(lead = 8)))
        val red = 0xFFBD433D.toInt()
        val blue = 0xFF2666B0.toInt()
        val profiles = listOf(historical)
        assertEquals(historical, ReminderProfiles.profile(EventPriority.RED, profiles))
        assertEquals(historical, ReminderProfiles.profile(EventPriority.DEFAULT, profiles, red))
        assertEquals(historical, ReminderProfiles.profile(EventPriority.RED, profiles, blue))
        assertEquals(ReminderProfiles.default(EventPriority.DEFAULT), ReminderProfiles.profile(EventPriority.DEFAULT, profiles, blue))

        val recoloredRule = ReminderProfile(EventPriority.DEFAULT, listOf(alarm(lead = 12)), colorArgb = red)
        val edited = profiles + recoloredRule
        assertEquals(recoloredRule, ReminderProfiles.profile(EventPriority.DEFAULT, edited, red))
        assertEquals(recoloredRule, ReminderProfiles.profile(EventPriority.RED, edited))
        assertEquals(historical, ReminderProfiles.profile(EventPriority.RED, edited, blue))
    }

    @Test fun normalizedSnapshotsKeepTenOpaqueDistinctColorsAndAllLegacyRules() {
        val historical = ReminderProfile(EventPriority.YELLOW, listOf(alarm(lead = 4)))
        val colors = (0 until 12).map { 0xFF330100.toInt() + it }
        val updatedFirst = ReminderProfile(EventPriority.DEFAULT, listOf(alarm(lead = 42)), colorArgb = colors.first())
        val profiles = listOf(historical, ReminderProfiles.default(EventPriority.DEFAULT, colorArgb = 0x00330100)) +
            colors.map { ReminderProfiles.default(EventPriority.DEFAULT, colorArgb = it) } + updatedFirst

        val normalized = ReminderProfiles.normalized(profiles)
        assertEquals(EventPriority.entries.size, normalized.count { it.colorArgb == null })
        assertEquals(colors.take(10), normalized.mapNotNull { it.colorArgb })
        assertEquals(historical, ReminderProfiles.profile(EventPriority.YELLOW, normalized))
        assertEquals(updatedFirst, ReminderProfiles.profile(EventPriority.DEFAULT, normalized, colors.first()))
    }

    @Test fun acknowledgedHighFrequencyProfileSleepsUntilNearestEndsOnBothDevices() {
        val first = CalendarEvent("first", "First", start, priority = EventPriority.RED)
        val later = first.copy(id = "later", startEpochMillis = start + minute)
        val profile = profile(notice(lead = 120, repeat = 1), alarm(lead = 120, repeat = 1))
        val key = ReminderPolicy.occurrenceKey(first, start)
        val now = start - 30 * minute
        val phone = ReminderPolicy.status(listOf(first, later), setOf(key), now, listOf(profile))
        val snapshot = CompanionReminderPolicy.project(listOf(first, later), setOf(key), "phone", 1, now, profiles = listOf(profile))
        val watch = CompanionReminderPolicy.status(snapshot, nowEpochMillis = now)
        assertEquals(end, phone.nextBoundaryEpochMillis)
        assertEquals(end, watch.nextBoundaryEpochMillis)
        assertNull(phone.alarm)
        assertNull(watch.alarm)
        assertNull(phone.urgent)
        assertNull(watch.urgent)
    }
}
