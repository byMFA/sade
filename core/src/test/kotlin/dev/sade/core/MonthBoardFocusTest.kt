package dev.sade.core

import org.junit.Assert.*
import org.junit.Test

class MonthBoardFocusTest {
    @Test fun everyFocusPositionGetsMostOfTheBoardAndAllOtherDaysShrink() {
        for (rows in 4..6) {
            val normalArea = 1f / (rows * 7)
            for (focus in 0 until rows * 7) {
                val rects = MonthBoardFocus.rectangles(rows, focus)
                assertEquals(.8f, rects[focus].width, .00001f)
                assertEquals(.8f, rects[focus].height, .00001f)
                assertTrue(rects[focus].width * rects[focus].height >= .5f)
                rects.forEachIndexed { index, rect ->
                    if (index != focus) assertTrue(rect.width * rect.height < normalArea)
                }
            }
        }
    }

    @Test fun animationBetweenNormalAndFocusedLayoutsKeepsEveryDateInsideAndApart() {
        for (rows in 4..6) for (focus in 0 until rows * 7) {
            val normal = MonthBoardFocus.rectangles(rows)
            val expanded = MonthBoardFocus.rectangles(rows, focus)
            for (fraction in listOf(.1f, .25f, .5f, .75f, .9f)) {
                val rects = normal.mapIndexed { index, start ->
                    val end = expanded[index]
                    fun mix(a: Float, b: Float) = a + (b - a) * fraction
                    MonthBoardRect(mix(start.left, end.left), mix(start.top, end.top),
                        mix(start.width, end.width), mix(start.height, end.height))
                }
                rects.forEach { rect ->
                    assertTrue(rect.left >= -.00001f && rect.top >= -.00001f)
                    assertTrue(rect.left + rect.width <= 1.00001f && rect.top + rect.height <= 1.00001f)
                }
                for (first in rects.indices) for (second in first + 1 until rects.size) {
                    val a = rects[first]; val b = rects[second]
                    val width = minOf(a.left + a.width, b.left + b.width) - maxOf(a.left, b.left)
                    val height = minOf(a.top + a.height, b.top + b.height) - maxOf(a.top, b.top)
                    assertFalse("rows=$rows focus=$focus progress=$fraction cells=$first,$second",
                        width > .00001f && height > .00001f)
                }
            }
        }
    }

    @Test fun allDatesRemainWithinTheViewportWithoutAnyOverlapAtEveryFocusPosition() {
        for (rows in 4..6) for (focus in 0 until rows * 7) {
            val rects = MonthBoardFocus.rectangles(rows, focus)
            rects.forEach { rect ->
                assertTrue(rect.left >= -.00001f && rect.top >= -.00001f)
                assertTrue(rect.left + rect.width <= 1.00001f && rect.top + rect.height <= 1.00001f)
                assertTrue(rect.width > 0 && rect.height > 0)
            }
            for (first in rects.indices) for (second in first + 1 until rects.size) {
                val a = rects[first]; val b = rects[second]
                val width = minOf(a.left + a.width, b.left + b.width) - maxOf(a.left, b.left)
                val height = minOf(a.top + a.height, b.top + b.height) - maxOf(a.top, b.top)
                assertFalse("rows=$rows focus=$focus cells=$first,$second", width > .00001f && height > .00001f)
            }
        }
    }

    @Test fun collapsedLayoutRestoresAllEqualSizeCellsInChronologicalOrder() {
        for (rows in 4..6) {
            val rects = MonthBoardFocus.rectangles(rows)
            assertEquals(rows * 7, rects.size)
            rects.forEachIndexed { index, rect ->
                assertEquals(index % 7 / 7f, rect.left, .00001f)
                assertEquals(index / 7 / rows.toFloat(), rect.top, .00001f)
                assertEquals(1f / 7, rect.width, .00001f)
                assertEquals(1f / rows, rect.height, .00001f)
            }
        }
    }
}
