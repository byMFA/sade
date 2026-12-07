package dev.sade.app.prayer

/** A selectable administrative place and its independently identified official prayer table. */
data class PrayerCity(
    val id: Int,
    val name: String,
    val provinceId: Int = id,
    val provinceName: String = name,
    val districtName: String = "Merkez",
    val prayerId: Int = id,
) {
    val pageUrl: String get() = "https://namazvakitleri.diyanet.gov.tr/tr-TR/$prayerId/"
    val displayName: String get() = "$provinceName · $districtName"
    val usesProvinceTimes: Boolean get() = id != prayerId
    val basisLabel: String get() = if (usesProvinceTimes) "$provinceName merkez vakitleri" else "Resmî Diyanet vakitleri"
}

object PrayerCities {
    // Directory verified against Diyanet city pages; initial code directory: idamedya.org/api/v1/namaz/iller.
    val all: List<PrayerCity> = listOf(
        PrayerCity(9146, "Adana"),
        PrayerCity(9158, "Adıyaman"),
        PrayerCity(9167, "Afyonkarahisar"),
        PrayerCity(9185, "Ağrı"),
        PrayerCity(9193, "Aksaray"),
        PrayerCity(9198, "Amasya"),
        PrayerCity(9206, "Ankara"),
        PrayerCity(9225, "Antalya"),
        PrayerCity(9238, "Ardahan"),
        PrayerCity(9246, "Artvin"),
        PrayerCity(9252, "Aydın"),
        PrayerCity(9270, "Balıkesir"),
        PrayerCity(9285, "Bartın"),
        PrayerCity(9288, "Batman"),
        PrayerCity(9295, "Bayburt"),
        PrayerCity(9297, "Bilecik"),
        PrayerCity(9303, "Bingöl"),
        PrayerCity(9311, "Bitlis"),
        PrayerCity(9315, "Bolu"),
        PrayerCity(9327, "Burdur"),
        PrayerCity(9335, "Bursa"),
        PrayerCity(9352, "Çanakkale"),
        PrayerCity(9359, "Çankırı"),
        PrayerCity(9370, "Çorum"),
        PrayerCity(9392, "Denizli"),
        PrayerCity(9402, "Diyarbakır"),
        PrayerCity(9414, "Düzce"),
        PrayerCity(9419, "Edirne"),
        PrayerCity(9432, "Elazığ"),
        PrayerCity(9440, "Erzincan"),
        PrayerCity(9451, "Erzurum"),
        PrayerCity(9470, "Eskişehir"),
        PrayerCity(9479, "Gaziantep"),
        PrayerCity(9494, "Giresun"),
        PrayerCity(9501, "Gümüşhane"),
        PrayerCity(9507, "Hakkari"),
        PrayerCity(20089, "Hatay"),
        PrayerCity(9522, "Iğdır"),
        PrayerCity(9528, "Isparta"),
        PrayerCity(9541, "İstanbul"),
        PrayerCity(9560, "İzmir"),
        PrayerCity(9577, "Kahramanmaraş"),
        PrayerCity(9581, "Karabük"),
        PrayerCity(9587, "Karaman"),
        PrayerCity(9594, "Kars"),
        PrayerCity(9609, "Kastamonu"),
        PrayerCity(9620, "Kayseri"),
        PrayerCity(9635, "Kırıkkale"),
        PrayerCity(9638, "Kırklareli"),
        PrayerCity(9646, "Kırşehir"),
        PrayerCity(9629, "Kilis"),
        PrayerCity(9654, "Kocaeli"),
        PrayerCity(9676, "Konya"),
        PrayerCity(9689, "Kütahya"),
        PrayerCity(9703, "Malatya"),
        PrayerCity(9716, "Manisa"),
        PrayerCity(9726, "Mardin"),
        PrayerCity(9737, "Mersin"),
        PrayerCity(9747, "Muğla"),
        PrayerCity(9755, "Muş"),
        PrayerCity(9760, "Nevşehir"),
        PrayerCity(9766, "Niğde"),
        PrayerCity(9782, "Ordu"),
        PrayerCity(9788, "Osmaniye"),
        PrayerCity(9799, "Rize"),
        PrayerCity(9807, "Sakarya"),
        PrayerCity(9819, "Samsun"),
        PrayerCity(9839, "Siirt"),
        PrayerCity(9847, "Sinop"),
        PrayerCity(9868, "Sivas"),
        PrayerCity(9831, "Şanlıurfa"),
        PrayerCity(9854, "Şırnak"),
        PrayerCity(9879, "Tekirdağ"),
        PrayerCity(9887, "Tokat"),
        PrayerCity(9905, "Trabzon"),
        PrayerCity(9914, "Tunceli"),
        PrayerCity(9919, "Uşak"),
        PrayerCity(9930, "Van"),
        PrayerCity(9935, "Yalova"),
        PrayerCity(9949, "Yozgat"),
        PrayerCity(9955, "Zonguldak")
    )
    val locations: List<PrayerCity> by lazy { PrayerDistrictCatalog.locations(all) }
    fun find(id: Int): PrayerCity? = locations.firstOrNull { it.id == id }
    fun districts(provinceId: Int): List<PrayerCity> {
        val collator = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("tr-TR"))
        return locations.filter { it.provinceId == provinceId }.sortedWith { a, b ->
            when {
                a.districtName == "Merkez" && b.districtName != "Merkez" -> -1
                b.districtName == "Merkez" && a.districtName != "Merkez" -> 1
                else -> collator.compare(a.districtName, b.districtName)
            }
        }
    }
}
