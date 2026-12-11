package dev.sade.core

import org.junit.Assert.*
import org.junit.Test

class CalendarWidgetPreviewTest {
    @Test fun compactSingleRowKeepsOneEventVisible() {
        val preview = CalendarWidgetPreview.weekPreview(44, 1, tight = true)
        assertEquals(1, preview.visibleCount)
        assertEquals(1, preview.maxLines)
    }

    @Test fun compactCrowdedDayKeepsItsEntryWithoutReservingAHiddenFooter() {
        val preview = CalendarWidgetPreview.weekPreview(44, 40, tight = true)
        assertEquals(1, preview.visibleCount)
        assertEquals(1, preview.maxLines)
    }

    @Test fun ordinarySmallWeekHasSpaceForOneTwoLineEventAndOverflowCount() {
        val preview = CalendarWidgetPreview.weekPreview(68, 4)
        assertEquals(1, preview.visibleCount)
        assertEquals(2, preview.maxLines)
    }

    @Test fun tallWeekShowsEveryEventWhenSixFit() {
        assertEquals(6, CalendarWidgetPreview.weekPreview(300, 6).visibleCount)
    }

    @Test fun crowdedTallWeekUsesSpaceWithoutPretendingAllFortyFit() {
        val preview = CalendarWidgetPreview.weekPreview(300, 40)
        assertTrue(preview.visibleCount >= 6)
        assertTrue(preview.visibleCount < 40)
    }

    @Test fun footerDoesNotDisplaceAnEventWhenTheWholeDayAlreadyFits() {
        assertEquals(6, CalendarWidgetPreview.weekPreview(178, 6).visibleCount)
        assertEquals(5, CalendarWidgetPreview.weekPreview(178, 7).visibleCount)
    }

    @Test fun largerAccessibilityTextReducesThePreviewInsteadOfClippingIt() {
        val ordinary = CalendarWidgetPreview.weekPreview(300, 40)
        val larger = CalendarWidgetPreview.weekPreview(300, 40, fontScale = 1.8f)
        assertTrue(larger.visibleCount > 0)
        assertTrue(larger.visibleCount < ordinary.visibleCount)
    }

    @Test fun emptyDayAndUnavailableHeightDoNotInventRows() {
        assertEquals(0, CalendarWidgetPreview.weekPreview(300, 0).visibleCount)
        assertEquals(0, CalendarWidgetPreview.weekPreview(-10, 6).visibleCount)
        assertEquals(0, CalendarWidgetPreview.weekPreview(28, 6).visibleCount)
    }

    @Test fun excessiveImportedRecordCountCannotCreateAnUnboundedPreviewParcel() {
        assertEquals(64, CalendarWidgetPreview.weekPreview(Int.MAX_VALUE, 10_000).visibleCount)
    }
}
