package dev.sade.core

import kotlin.math.ceil

/** Fits the weekly preview to its cell; the focused day keeps the complete scrollable list. */
object CalendarWidgetPreview {
    data class Preview(val visibleCount: Int, val maxLines: Int)

    private const val MAX_PREVIEW_ROWS = 64

    fun weekPreview(
        rowHeightDp: Int,
        eventCount: Int,
        fontScale: Float = 1f,
        tight: Boolean = false,
        dateHeightDp: Int = 28,
    ): Preview {
        val count = eventCount.coerceAtLeast(0)
        val lines = if (tight) 1 else 2
        val dateHeight = dateHeightDp.coerceAtLeast(0)
        if (count == 0 || rowHeightDp <= dateHeight) return Preview(0, lines)

        val scale = fontScale.takeIf { it.isFinite() && it > 0f }?.toDouble() ?: 1.0
        val fontSp = if (tight) 9.0 else 9.5
        val textLine = ceil(fontSp * 1.25 * scale).coerceIn(1.0, Int.MAX_VALUE.toDouble()).toLong()
        val labelHeight = textLine * lines + 1L
        val available = rowHeightDp.toLong() - dateHeight
        val withoutFooter = (available / labelHeight).coerceAtMost(MAX_PREVIEW_ROWS.toLong()).toInt()
        if (count <= withoutFooter) return Preview(count, lines)

        // The compact preview omits +N; reserve its line only in the regular layout.
        val footerHeight = if (tight) 0L else ceil(10.0 * scale).coerceIn(1.0, Int.MAX_VALUE.toDouble()).toLong()
        val withFooter = ((available - footerHeight).coerceAtLeast(0L) / labelHeight)
            .coerceAtMost(MAX_PREVIEW_ROWS.toLong()).toInt()
        return Preview(withFooter.coerceAtMost(count), lines)
    }
}
