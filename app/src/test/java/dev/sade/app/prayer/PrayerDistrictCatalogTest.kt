package dev.sade.app.prayer

import org.junit.Assert.*
import org.junit.Test

class PrayerDistrictCatalogTest {
    @Test fun administrativeDistrictDirectoryHasFullCoverageAndUnambiguousIds() {
        // 973 administrative districts plus 30 metropolitan Merkez options.
        assertEquals(81, PrayerCities.all.size)
        assertEquals(1003, PrayerCities.locations.size)
        assertEquals(1003, PrayerCities.locations.map { it.id }.distinct().size)
        assertEquals(869, PrayerCities.locations.count { !it.usesProvinceTimes })
        assertEquals(134, PrayerCities.locations.count { it.usesProvinceTimes })
        PrayerCities.all.forEach { province ->
            val districts = PrayerCities.districts(province.id)
            assertTrue(districts.isNotEmpty())
            assertEquals("Merkez", districts.first().districtName)
            assertEquals(province, districts.first())
            assertTrue(districts.all { it.provinceName == province.name && it.provinceId == province.id })
        }
    }

    @Test fun kastamonuAllTwentyDistrictsUseTheirRealPublishedTable() {
        val districts = PrayerCities.districts(9609)
        assertEquals(20, districts.size)
        assertTrue(districts.none { it.usesProvinceTimes })
        listOf("Merkez" to 9609, "Araç" to 9599, "Taşköprü" to 9613, "Tosya" to 9614).forEach { (name, code) ->
            val location = districts.single { it.districtName == name }
            assertEquals(code, location.id)
            assertEquals(code, location.prayerId)
            assertEquals("Kastamonu · $name", location.displayName)
            assertTrue(location.pageUrl.contains("/tr-TR/$code/"))
        }
    }

    @Test fun districtWithoutSeparateOfficialTableNeverPretendsItsCentreIsDistrictSpecific() {
        val fatih = PrayerCities.districts(9541).single { it.districtName == "Fatih" }
        assertTrue(fatih.usesProvinceTimes)
        assertNotEquals(9541, fatih.id)
        assertEquals(9541, fatih.prayerId)
        assertEquals("İstanbul · Fatih", fatih.displayName)
        assertEquals("İstanbul merkez vakitleri", fatih.basisLabel)
        assertEquals(40, PrayerCities.districts(9541).size)
        assertEquals(fatih, PrayerCities.find(fatih.id))
    }

    @Test fun officialLegacySpellingAliasesKeepIndependentTables() {
        val dogubayazit = PrayerCities.districts(9185).single { it.districtName == "Doğubayazıt" }
        assertFalse(dogubayazit.usesProvinceTimes)
        assertEquals(9187, dogubayazit.prayerId)
        val marmara = PrayerCities.districts(9879).single { it.districtName == "Marmaraereğlisi" }
        assertFalse(marmara.usesProvinceTimes)
        val eregli = PrayerCities.districts(9955).single { it.districtName == "Ereğli" }
        assertFalse(eregli.usesProvinceTimes)
        assertEquals(9954, eregli.prayerId)
    }

    @Test fun oldProvinceCentreSelectionRemainsValidAfterUpgrade() {
        assertEquals("İstanbul", PrayerCities.find(9541)?.name)
        assertEquals("Merkez", PrayerCities.find(9541)?.districtName)
        assertFalse(PrayerCities.find(9541)!!.usesProvinceTimes)
        assertNull(PrayerCities.find(-1))
        assertTrue(PrayerCities.districts(-1).isEmpty())
    }
}
