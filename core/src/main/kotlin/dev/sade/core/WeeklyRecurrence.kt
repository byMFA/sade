package dev.sade.core

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class EventOccurrence(val event: CalendarEvent, val startEpochMillis: Long) {
    val endEpochMillis: Long
        get() {
            val duration = event.durationMinutes.coerceAtLeast(0).toLong() * 60_000L
            return if (startEpochMillis > Long.MAX_VALUE - duration) Long.MAX_VALUE else startEpochMillis + duration
        }
}

/**
 * Weekly instances retain the anchor's local weekday and clock time, never a fixed 168-hour interval.
 * A nonexistent DST clock time moves forward for that instance only. An overlap uses its earlier
 * offset, except that the original anchor is always preserved exactly as it was saved.
 */
object WeeklyRecurrence {
    fun nextOccurrence(
        event: CalendarEvent,
        afterEpochMillis: Long = System.currentTimeMillis(),
        includeOngoing: Boolean = true
    ): EventOccurrence? {
        if (afterEpochMillis == Long.MAX_VALUE) return null
        if (!event.repeatWeekly) {
            val instance = EventOccurrence(event, event.startEpochMillis)
            return instance.takeIf {
                if (includeOngoing) it.endEpochMillis > afterEpochMillis else it.startEpochMillis > afterEpochMillis
            }
        }
        val series = series(event) ?: return null
        val duration = event.durationMinutes.coerceAtLeast(0).toLong() * 60_000L
        val underflows = includeOngoing && afterEpochMillis < Long.MIN_VALUE + duration
        val lowerBound = when {
            underflows -> Long.MIN_VALUE
            includeOngoing -> afterEpochMillis - duration
            else -> afterEpochMillis
        }
        val index = firstIndex(series, lowerBound, inclusive = underflows) ?: return null
        val start = series.startAt(index) ?: return null
        return EventOccurrence(event, start).takeIf {
            if (includeOngoing) it.endEpochMillis > afterEpochMillis else it.startEpochMillis > afterEpochMillis
        }
    }

    /** Returns instances whose START falls within [fromInclusive, untilExclusive), capped at maxCount. */
    fun occurrencesBetween(
        event: CalendarEvent,
        fromInclusive: Long,
        untilExclusive: Long,
        maxCount: Int = 500
    ): List<EventOccurrence> {
        if (fromInclusive >= untilExclusive || maxCount <= 0) return emptyList()
        if (!event.repeatWeekly) {
            return if (event.startEpochMillis >= fromInclusive && event.startEpochMillis < untilExclusive)
                listOf(EventOccurrence(event, event.startEpochMillis)) else emptyList()
        }
        val series = series(event) ?: return emptyList()
        var index = firstIndex(series, fromInclusive, inclusive = true) ?: return emptyList()
        val result = ArrayList<EventOccurrence>()
        while (result.size < maxCount) {
            val start = series.startAt(index) ?: break
            if (start >= untilExclusive) break
            result += EventOccurrence(event, start)
            if (index == Long.MAX_VALUE) break
            index++
        }
        return result
    }

    fun isOccurrence(event: CalendarEvent, startEpochMillis: Long): Boolean {
        if (startEpochMillis < event.startEpochMillis) return false
        if (startEpochMillis == event.startEpochMillis) return true
        if (!event.repeatWeekly) return false
        val series = series(event) ?: return false
        val index = firstIndex(series, startEpochMillis, inclusive = true) ?: return false
        return series.startAt(index) == startEpochMillis
    }

    private data class Series(val event: CalendarEvent, val zone: ZoneId, val anchor: LocalDateTime) {
        fun startAt(index: Long): Long? = try {
            if (index == 0L) event.startEpochMillis
            else anchor.plusWeeks(index).atZone(zone).toInstant().toEpochMilli()
        } catch (_: DateTimeException) { null } catch (_: ArithmeticException) { null }
    }

    private fun series(event: CalendarEvent): Series? = try {
        val zone = try {
            if (event.repeatZoneId.isBlank()) ZoneId.systemDefault() else ZoneId.of(event.repeatZoneId)
        } catch (_: DateTimeException) { ZoneId.systemDefault() }
        Series(event, zone, Instant.ofEpochMilli(event.startEpochMillis).atZone(zone).toLocalDateTime())
    } catch (_: DateTimeException) { null }

    /** Jump directly to the relevant week; the correction loop never scans from the saved anchor. */
    private fun firstIndex(series: Series, bound: Long, inclusive: Boolean): Long? {
        return try {
            val date = Instant.ofEpochMilli(bound).atZone(series.zone).toLocalDate()
            var index = ChronoUnit.WEEKS.between(series.anchor.toLocalDate(), date).coerceAtLeast(0L)
            // The local-date estimate is at most one weekly boundary behind the desired clock time.
            // A few extra slots allow unusual historical timezone changes without an unbounded search.
            var found: Long? = null
            repeat(4) {
                if (found == null) {
                    val start = series.startAt(index) ?: return null
                    if (start > bound || inclusive && start == bound) found = index
                    else index++
                }
            }
            found
        } catch (_: DateTimeException) { null } catch (_: ArithmeticException) { null }
    }
}
