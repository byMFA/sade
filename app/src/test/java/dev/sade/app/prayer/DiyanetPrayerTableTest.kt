package dev.sade.app.prayer

import dev.sade.core.Prayer
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class DiyanetPrayerTableTest {
    private val date = LocalDate.of(2026, 12, 6)
    private fun row(day: String = "06 Aralık 2026 Pazar", clocks: List<String> = listOf("06:36", "08:07", "13:00", "15:22", "17:43", "19:09")) =
        "<tr><td>$day</td><td>27 Cemaziyelahir 1448</td>${clocks.joinToString("") { "<td>$it</td>" }}</tr>"
    private fun table(rows: String = row(), headers: String = "") = """
        <table class="table vakit-table"><thead><tr>${if (headers.isNotBlank()) headers else listOf("Miladi Tarih", "Hicri Tarih", "İmsak", "G&#252;neş", "&#214;ğle", "İkindi", "Akşam", "Yatsı").joinToString("") { "<th scope='col'>$it</th>" }}</tr></thead><tbody>$rows</tbody></table>
    """.trimIndent()

    @Test fun officialEightColumnSchemaUsesGregorianDateAndIncludesPublishedSunrise() {
        val times = DiyanetPrayerTable.parse(table()).getValue(date)
        assertEquals(6, times.size)
        assertEquals(LocalTime.of(6, 36), times[Prayer.SABAH])
        assertEquals(LocalTime.of(8, 7), times[Prayer.GUNES])
        assertEquals(LocalTime.of(13, 0), times[Prayer.OGLE])
        assertEquals(LocalTime.of(15, 22), times[Prayer.IKINDI])
        assertEquals(LocalTime.of(17, 43), times[Prayer.AKSAM])
        assertEquals(LocalTime.of(19, 9), times[Prayer.YATSI])
    }

    @Test fun weeklyMonthlyYearlyDuplicateRowsMustAgree() {
        val html = table() + table(row() + row("07 Aralık 2026 Pazartesi"))
        assertEquals(setOf(date, date.plusDays(1)), DiyanetPrayerTable.parse(html).keys)
    }

    @Test(expected = PrayerDataException::class)
    fun conflictingOfficialTablesAreRejectedRatherThanPickingOne() {
        DiyanetPrayerTable.parse(table() + table(row(clocks = listOf("06:36", "08:07", "13:00", "15:22", "17:44", "19:09"))))
    }

    @Test fun unrelatedTablesAndUnknownColumnOrderAreNotInterpretedAsPrayerData() {
        val wrongHeaders = listOf("Miladi Tarih", "Hicri Tarih", "İmsak", "Güneş", "İkindi", "Öğle", "Akşam", "Yatsı").joinToString("") { "<th>$it</th>" }
        assertTrue(DiyanetPrayerTable.parse(table(headers = wrongHeaders)).isEmpty())
    }

    @Test(expected = PrayerDataException::class)
    fun invalidTimeCannotSilentlyBecomeZeroOrAnotherColumn() {
        DiyanetPrayerTable.parse(table(row(clocks = listOf("06:36", "08:07", "13:00", "25:22", "17:43", "19:09"))))
    }

    @Test(expected = PrayerDataException::class)
    fun unorderedSixPrayerClockColumnsAreRejected() {
        DiyanetPrayerTable.parse(table(row(clocks = listOf("06:36", "08:07", "15:22", "13:00", "17:43", "19:09"))))
    }

    @Test(expected = PrayerDataException::class)
    fun invalidGregorianDateDoesNotFallBackToHijriOrToday() {
        DiyanetPrayerTable.parse(table(row(day = "31 Şubat 2026 Salı")))
    }

    @Test fun NumericEntitiesAndWhitespaceDoNotChangeExactDateOrTime() {
        val parsed = DiyanetPrayerTable.parse(table(row(day = "30 Aralık 2026 &#199;arşamba")).replace("<td>13:00</td>", "<td> <span>13:00</span>&nbsp; </td>"))
        assertEquals(LocalTime.of(13, 0), parsed.getValue(LocalDate.of(2026, 12, 30))[Prayer.OGLE])
        assertNull(parsed[date])
    }

    @Test fun allEightyOneCityCodesAreUniqueAndUseTheOfficialHttpsHost() {
        assertEquals(81, PrayerCities.all.size)
        assertEquals(81, PrayerCities.all.map { it.id }.distinct().size)
        assertEquals(81, PrayerCities.all.map { it.name }.distinct().size)
        assertEquals("İstanbul", PrayerCities.find(9541)?.name)
        assertTrue(PrayerCities.all.all { it.pageUrl.startsWith("https://namazvakitleri.diyanet.gov.tr/tr-TR/") })
    }
}
