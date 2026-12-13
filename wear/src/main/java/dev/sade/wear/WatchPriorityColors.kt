package dev.sade.wear

import dev.sade.core.CalendarEvent
import dev.sade.core.EventColors
import dev.sade.core.EventPriority

/** Shared accents keep the six-row card and full alarm surface readable. */
object WatchPriorityColors {
    fun eventAccent(event: CalendarEvent, background: Int): Int =
        event.colorArgb?.let { EventColors.readableAccent(it, background) } ?: accent(event.priority)

    fun accent(priority: EventPriority): Int = when (priority) {
        EventPriority.RED -> 0xFFE57373.toInt()
        EventPriority.ORANGE -> 0xFFF2A65A.toInt()
        EventPriority.YELLOW -> 0xFFF0CF65.toInt()
        EventPriority.DEFAULT -> 0xFFF5F2EA.toInt()
    }
    fun alarmBackground(priority: EventPriority): Int = when (priority) {
        EventPriority.ORANGE -> 0xFFB85C19.toInt()
        EventPriority.YELLOW -> 0xFFD6B642.toInt()
        else -> 0xFFB3261E.toInt()
    }
    fun alarmForeground(priority: EventPriority): Int = if (priority == EventPriority.YELLOW) 0xFF191D18.toInt() else 0xFFF5F2EA.toInt()
}
