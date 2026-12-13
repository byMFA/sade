package dev.sade.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest

/** A reminder belongs to one concrete occurrence and the version of the plan the user saw. */
data class ReminderStatus(
    val nearest: EventOccurrence?,
    val occurrenceKey: String?,
    val acknowledged: Boolean,
    val urgent: EventOccurrence?,
    val alarm: EventOccurrence?,
    val nextBoundaryEpochMillis: Long?
)

enum class ReminderStage(val leadMillis: Long) {
    THREE_HOURS(ReminderPolicy.THREE_HOURS),
    ONE_HOUR(ReminderPolicy.ONE_HOUR)
}

data class ReminderStageMoment(val stage: ReminderStage, val dueEpochMillis: Long)

/** Pure timing/selection rules shared by the widget, notification actions and audible alarm. */
object ReminderPolicy {
    const val THREE_HOURS = 3 * 60 * 60_000L
    const val ONE_HOUR = 60 * 60_000L
    const val HALF_HOUR = 30 * 60_000L

    fun status(
        events: List<CalendarEvent>,
        acknowledgedKeys: Set<String>,
        nowEpochMillis: Long = System.currentTimeMillis(),
        profiles: List<ReminderProfile> = ReminderProfiles.defaults()
    ): ReminderStatus {
        // Keep the closest plan even when it is acknowledged. Acknowledgment must not
        // promote another plan into a second, simultaneous warning/alarm.
        val nearest = UpcomingAgenda.nextOccurrences(events.filterNot { it.allDay }, nowEpochMillis, limit = 1).firstOrNull()
            ?: return ReminderStatus(null, null, false, null, null, null)
        val key = occurrenceKey(nearest)
        val acknowledged = key in acknowledgedKeys
        val profile = ReminderProfiles.profile(nearest.event.priority, profiles, nearest.event.colorArgb)
        val urgent = nearest.takeIf { !acknowledged && nowEpochMillis >= ProfileReminderPolicy.urgentEpoch(it.startEpochMillis, profile) }
        val alarm = nearest.takeIf { !acknowledged && ProfileReminderPolicy.alarmWindowAt(it.startEpochMillis, it.endEpochMillis, profile, nowEpochMillis) != null }
        val boundary = if (acknowledged) nearest.endEpochMillis.takeIf { it > nowEpochMillis }
            else ProfileReminderPolicy.nextBoundaryEpoch(nearest.startEpochMillis, nearest.endEpochMillis, profile, nowEpochMillis)
        return ReminderStatus(nearest, key, acknowledged, urgent, alarm, boundary)
    }

    fun occurrenceKey(occurrence: EventOccurrence): String =
        occurrenceKey(occurrence.event, occurrence.startEpochMillis)

    /**
     * Full edits invalidate awareness of the old content, including a renamed plan or
     * changed note/location. A weekly plan's next occurrence always receives a new key.
     * Length-prefixed fields avoid delimiter collisions in imported titles and IDs.
     */
    fun occurrenceKey(event: CalendarEvent, startEpochMillis: Long): String {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.writeText("sade-reminder-v1")
            output.writeText(event.id)
            output.writeText(event.title)
            output.writeLong(event.startEpochMillis)
            output.writeInt(event.durationMinutes)
            output.writeText(event.note)
            output.writeBoolean(event.repeatWeekly)
            output.writeText(event.repeatZoneId)
            output.writeLong(startEpochMillis)
            // Legacy default hashes remain byte-for-byte unchanged after migration.
            if (event.priority != EventPriority.DEFAULT) { output.writeText("priority"); output.writeText(event.priority.name) }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray())
        val hex = CharArray(digest.size * 2)
        val alphabet = "0123456789abcdef"
        digest.forEachIndexed { index, byte ->
            val unsigned = byte.toInt() and 0xff
            hex[index * 2] = alphabet[unsigned ushr 4]
            hex[index * 2 + 1] = alphabet[unsigned and 15]
        }
        return "v1:" + String(hex)
    }

    /** Notification moments are independent of which plan currently owns the warning. */
    fun notificationStages(event: CalendarEvent, startEpochMillis: Long): List<ReminderStageMoment> {
        if (event.allDay || !WeeklyRecurrence.isOccurrence(event, startEpochMillis)) return emptyList()
        return ReminderStage.entries.map { stage ->
            ReminderStageMoment(stage, before(startEpochMillis, stage.leadMillis))
        }
    }

    private fun before(start: Long, lead: Long): Long =
        if (start < Long.MIN_VALUE + lead) Long.MIN_VALUE else start - lead

    private fun DataOutputStream.writeText(value: String) {
        writeInt(value.length)
        writeChars(value)
    }
}
