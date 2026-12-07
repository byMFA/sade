package dev.sade.core

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class MonthBoardDay(val date: LocalDate, val occurrences: List<EventOccurrence>)

/** Normalized rectangles used by the focus calendar, independent of screen density. */
data class MonthBoardRect(val left: Float, val top: Float, val width: Float, val height: Float)

object MonthBoardFocus {
    fun rectangles(rows: Int, focusedIndex: Int? = null): List<MonthBoardRect> {
        require(rows in 4..6)
        require(focusedIndex == null || focusedIndex in 0 until rows * 7)
        val baseWidth = 1f / 7
        val baseHeight = 1f / rows
        if (focusedIndex == null) return List(rows * 7) { index ->
            MonthBoardRect(index % 7 * baseWidth, index / 7 * baseHeight, baseWidth, baseHeight)
        }
        val focusColumn = focusedIndex % 7
        val focusRow = focusedIndex / 7
        // Leave a little context around the chosen date while giving its plans most
        // of the calendar. This keeps the target readable even in a six-week month.
        val focusWidth = .8f
        val focusHeight = .8f
        val widths = List(7) { if (it == focusColumn) focusWidth else (1f - focusWidth) / 6 }
        val heights = List(rows) { if (it == focusRow) focusHeight else (1f - focusHeight) / (rows - 1) }
        return List(rows * 7) { index ->
            val column = index % 7
            val row = index / 7
            val slotWidth = widths[column]
            val slotHeight = heights[row]
            val width = if (index == focusedIndex) slotWidth else minOf(slotWidth, baseWidth * .9f)
            val height = if (index == focusedIndex) slotHeight else minOf(slotHeight, baseHeight * .9f)
            MonthBoardRect(widths.take(column).sum() + (slotWidth - width) / 2,
                heights.take(row).sum() + (slotHeight - height) / 2, width, height)
        }
    }
}

/** Sunday-first calendar cells, including the adjacent days needed to finish each week. */
object MonthBoard {
    fun days(month: YearMonth, events: List<CalendarEvent>, zone: ZoneId): List<MonthBoardDay> {
        val offset = month.atDay(1).dayOfWeek.value % 7
        val first = month.atDay(1).minusDays(offset.toLong())
        val count = ((offset + month.lengthOfMonth() + 6) / 7) * 7
        val from = first.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = first.plusDays(count.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        val byDay = events.flatMap { WeeklyRecurrence.occurrencesBetween(it, from, until) }
            .sortedWith(compareBy<EventOccurrence> { it.startEpochMillis }.thenBy { it.event.id })
            .groupBy { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() }
        return List(count) { index ->
            val date = first.plusDays(index.toLong())
            MonthBoardDay(date, byDay[date].orEmpty())
        }
    }
}
