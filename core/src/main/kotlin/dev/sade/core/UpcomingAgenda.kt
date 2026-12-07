package dev.sade.core

import java.util.PriorityQueue

/** A chronological merge of real instances, including the next weeks of recurring plans. */
object UpcomingAgenda {
    private const val MAX_LIMIT = 1_000

    fun nextOccurrences(
        events: List<CalendarEvent>,
        nowEpochMillis: Long = System.currentTimeMillis(),
        limit: Int = 6
    ): List<EventOccurrence> {
        if (limit <= 0 || events.isEmpty()) return emptyList()
        val count = limit.coerceAtMost(MAX_LIMIT)
        val queue = PriorityQueue<EventOccurrence>(
            compareBy<EventOccurrence> { it.startEpochMillis }.thenByDescending { it.event.priority.rank }.thenBy { it.event.id }
        )
        // One saved series owns one ID. Replayed/duplicated input must not duplicate its instances.
        events.distinctBy { it.id }.forEach { event ->
            WeeklyRecurrence.nextOccurrence(event, nowEpochMillis, includeOngoing = true)?.let(queue::add)
        }
        val result = ArrayList<EventOccurrence>(count)
        while (result.size < count && queue.isNotEmpty()) {
            val occurrence = queue.remove()
            result += occurrence
            if (occurrence.event.repeatWeekly) {
                WeeklyRecurrence.nextOccurrence(
                    occurrence.event, occurrence.startEpochMillis, includeOngoing = false
                )?.takeIf { it.startEpochMillis > occurrence.startEpochMillis }?.let(queue::add)
            }
        }
        return result
    }
}
