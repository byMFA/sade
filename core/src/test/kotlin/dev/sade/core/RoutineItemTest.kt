package dev.sade.core

import org.junit.Assert.*
import org.junit.Test

class RoutineItemTest {
    private fun item(input: String): RoutineItem {
        val result = RoutineParser.parse(input)
        assertTrue("$input: $result", result is RoutineParseResult.Success)
        return (result as RoutineParseResult.Success).item
    }

    private fun rejected(input: String) {
        assertTrue("Should reject $input", RoutineParser.parse(input) is RoutineParseResult.NeedsInput)
    }

    @Test fun naturalClockSuffix() {
        val item = item("5.00 da kalkış")
        assertEquals(300, item.timeMinutes)
        assertEquals("Kalkış", item.title)
        assertEquals("05.00", item.timeLabel)
    }
    @Test fun colonAndLeadingZero() { assertEquals(300, item("05:00 Kalkış").timeMinutes) }
    @Test fun attachedSuffix() { assertEquals("Kalkış", item("5.00da kalkış").title) }
    @Test fun straightApostrophe() { assertEquals("Kalkış", item("05.00'da kalkış").title) }
    @Test fun curlyApostrophe() { assertEquals("Kalkış", item("05.00’da kalkış").title) }
    @Test fun alternativeSuffixes() {
        assertEquals("Yürüyüş", item("08.00'de yürüyüş").title)
        assertEquals("Ders", item("13.00'te ders").title)
    }
    @Test fun punctuationAfterClock() { assertEquals("Kahvaltı", item("08.30 — kahvaltı").title) }
    @Test fun optionalTime() {
        val item = item("kitap oku")
        assertNull(item.timeMinutes)
        assertNull(item.timeLabel)
        assertEquals("Kitap oku", item.title)
    }
    @Test fun trimsWhitespace() { assertEquals("Su iç", item("  su   iç  ").title) }
    @Test fun preservesProperNames() { assertEquals("Ahmet ile yürüyüş", item("07.00 Ahmet ile yürüyüş").title) }
    @Test fun turkishCapitalization() { assertEquals("İlaç", item("8.00 ilaç").title) }
    @Test fun suffixDoesNotEatTitle() { assertEquals("Daha çok oku", item("06.00 daha çok oku").title) }
    @Test fun timeBounds() {
        assertEquals(0, item("0.00 gece notu").timeMinutes)
        assertEquals(1439, item("23.59 gün sonu").timeMinutes)
    }
    @Test fun invalidHour() { rejected("24.00 kalkış"); rejected("25.00 kalkış") }
    @Test fun invalidMinute() { rejected("05.60 kalkış") }
    @Test fun incompleteMinute() { rejected("5.0 kalkış"); rejected("5: kalkış") }
    @Test fun emptyTitle() { rejected("05.00"); rejected("05.00 da"); rejected("05.00 —") }
    @Test fun blankInput() { rejected(""); rejected("  \n ") }
    @Test fun oversizedTitle() { rejected("05.00 " + "a".repeat(301)); rejected("a".repeat(1001)) }
    @Test fun maxTitleAccepted() { assertEquals(300, item("a".repeat(300)).title.length) }
    @Test fun hugeNumbersDoNotOverflow() { rejected("99999999999999999999999999.00 kalkış"); rejected("05.999999999999999999999 kalkış") }
    @Test fun inputRoundTrip() {
        val original = item("5.00 da kalkış")
        val reparsed = item(original.inputText)
        assertEquals(original.title, reparsed.title)
        assertEquals(original.timeMinutes, reparsed.timeMinutes)
    }
}
