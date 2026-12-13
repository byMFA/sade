package dev.sade.core

/** Keys originate from the phone's full source event, before notes/IDs are trimmed for the watch. */
data class CompanionReminderOccurrence(
    val key: String,
    val title: String,
    val startEpochMillis: Long,
    val durationMinutes: Int,
    val priority: EventPriority = EventPriority.DEFAULT,
    val colorArgb: Int? = null,
) {
    val endEpochMillis: Long get() = startEpochMillis + durationMinutes.toLong() * 60_000L
}

data class CompanionReminderSnapshot(
    val sourceId: String,
    val revision: Long,
    val updatedAt: Long,
    val occurrences: List<CompanionReminderOccurrence>,
    val acknowledgedKeys: Set<String>,
    val profiles: List<ReminderProfile> = ReminderProfiles.defaults(),
)

data class CompanionReminderStatus(
    val nearest: CompanionReminderOccurrence?,
    val acknowledged: Boolean,
    val urgent: CompanionReminderOccurrence?,
    val alarm: CompanionReminderOccurrence?,
    val nextBoundaryEpochMillis: Long?,
)

/** Same nearest/ack/escalation rules as the phone, using authoritative occurrence tokens. */
object CompanionReminderPolicy {
    private val tokenPattern = Regex("v1:[0-9a-f]{64}")
    fun project(events: List<CalendarEvent>, acknowledged: Set<String>, sourceId: String, revision: Long,
                nowEpochMillis: Long, limit: Int = 100, profiles: List<ReminderProfile> = ReminderProfiles.defaults()): CompanionReminderSnapshot {
        val items = UpcomingAgenda.nextOccurrences(events.filterNot { it.allDay }, nowEpochMillis, limit.coerceIn(0, 100))
            .map { CompanionReminderOccurrence(ReminderPolicy.occurrenceKey(it), it.event.title,
                it.startEpochMillis, it.event.durationMinutes, it.event.priority, it.event.colorArgb) }
        val valid = items.mapTo(hashSetOf()) { it.key }
        return CompanionReminderSnapshot(sourceId, revision, nowEpochMillis, items, acknowledged.intersect(valid), ReminderProfiles.normalized(profiles))
    }

    fun status(snapshot: CompanionReminderSnapshot, optimisticAcknowledged: Set<String> = emptySet(),
               nowEpochMillis: Long = System.currentTimeMillis()): CompanionReminderStatus {
        // minBy retains source ordering for equal starts. The phone orders ties by original event ID.
        val nearest = snapshot.occurrences.filter { valid(it) && it.endEpochMillis > nowEpochMillis }
            .minWithOrNull(compareBy<CompanionReminderOccurrence> { it.startEpochMillis }.thenByDescending { it.priority.rank })
            ?: return CompanionReminderStatus(null, false, null, null, null)
        val acknowledged = nearest.key in snapshot.acknowledgedKeys || nearest.key in optimisticAcknowledged
        val profile = ReminderProfiles.profile(nearest.priority, snapshot.profiles, nearest.colorArgb)
        val urgent = nearest.takeIf { !acknowledged && nowEpochMillis >= ProfileReminderPolicy.urgentEpoch(it.startEpochMillis, profile) }
        val alarm = nearest.takeIf { !acknowledged && ProfileReminderPolicy.alarmWindowAt(it.startEpochMillis, it.endEpochMillis, profile, nowEpochMillis) != null }
        val next = if (acknowledged) nearest.endEpochMillis.takeIf { it > nowEpochMillis }
            else ProfileReminderPolicy.nextBoundaryEpoch(nearest.startEpochMillis, nearest.endEpochMillis, profile, nowEpochMillis)
        return CompanionReminderStatus(nearest, acknowledged, urgent, alarm, next)
    }

    fun notificationStages(occurrence: CompanionReminderOccurrence): List<ReminderStageMoment> =
        if (!valid(occurrence)) emptyList() else ReminderStage.entries.map {
            ReminderStageMoment(it, occurrence.startEpochMillis - it.leadMillis)
        }

    fun valid(occurrence: CompanionReminderOccurrence): Boolean =
        tokenPattern.matches(occurrence.key) && occurrence.title.isNotBlank() &&
            occurrence.title.length <= 300 && occurrence.startEpochMillis in 0L..32_503_680_000_000L &&
            occurrence.durationMinutes > 0 &&
            (occurrence.colorArgb == null || occurrence.colorArgb ushr 24 == 0xFF)
}
