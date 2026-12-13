package dev.sade.core

import java.util.UUID

data class CalendarEvent(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val startEpochMillis: Long,
    val durationMinutes: Int = 60,
    val note: String = "",
    val repeatWeekly: Boolean = false,
    val repeatZoneId: String = "",
    val allDay: Boolean = false,
    /** An expanded occurrence whose source repeats weekly; never expands a second time. */
    val sourceWeekly: Boolean = false,
    val priority: EventPriority = EventPriority.DEFAULT,
    /** Optional display color. Reminder policy still uses [priority]. */
    val colorArgb: Int? = null,
) {
    val showsWeeklyRepeat: Boolean get() = repeatWeekly || sourceWeekly
}

sealed interface ParseResult {
    data class Success(val event: CalendarEvent) : ParseResult
    data class NeedsInput(val message: String) : ParseResult
}
