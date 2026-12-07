package dev.sade.app.prayer

import android.content.Context
import android.os.Looper
import android.util.AtomicFile
import dev.sade.core.Prayer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

val PrayerZone: ZoneId = ZoneId.of("Europe/Istanbul")

data class PrayerDay(
    val city: PrayerCity,
    val date: LocalDate,
    val times: Map<Prayer, LocalTime>,
    val fetchedAt: Long,
    val fromCache: Boolean = false,
    val refreshError: String? = null,
) {
    val zone: ZoneId get() = PrayerZone
    fun time(prayer: Prayer): LocalTime = times.getValue(prayer)
}

class PrayerDataException(message: String) : IOException(message)

/** Reads dated rows from the official Diyanet page. There is no calculated-time fallback. */
class PrayerRepository(context: Context) {
    private val app = context.applicationContext
    private val settings = app.getSharedPreferences("sade_prayer_settings_v1", Context.MODE_PRIVATE)
    private val cacheDirectory get() = File(app.filesDir, "prayer-v1")

    fun selectedCity(): PrayerCity? = PrayerCities.find(settings.getInt("city", -1))

    fun selectCity(city: PrayerCity?) {
        require(city == null || PrayerCities.find(city.id) == city)
        check(settings.edit().apply { if (city == null) remove("city") else putInt("city", city.id) }.commit())
    }

    /** Cache-only disk read. Never takes the potentially long-running network mutex. */
    fun cachedDay(city: PrayerCity, date: LocalDate): PrayerDay? {
        require(PrayerCities.find(city.id) == city)
        return readCache(city)?.days?.get(date)?.copy(fromCache = true)
    }

    /** Blocking: invoke on Dispatchers.IO or an existing background command worker. */
    fun getDay(city: PrayerCity, date: LocalDate, forceRefresh: Boolean = false): PrayerDay {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Namaz vakitleri arka planda yüklenmeli." }
        require(PrayerCities.find(city.id) == city)
        return synchronized(locks.getOrPut(city.id) { Any() }) {
            val cached = readCache(city)
            val cachedDay = cached?.days?.get(date)
            val now = System.currentTimeMillis()
            if (!forceRefresh && cached != null && !PrayerRefreshPolicy.needsRefresh(cached.fetchedAt, now)) {
                return@synchronized cachedDay?.copy(fromCache = true) ?: throw unpublished()
            }
            val lastFailure = settings.getLong("failure_at_${city.id}", 0L)
            if (!forceRefresh && !PrayerRefreshPolicy.retryAllowed(lastFailure, now)) {
                val message = settings.getString("failure_message_${city.id}", null)
                    ?: "Vakitler yenilenemedi. İnternet bağlantını kontrol et."
                return@synchronized cachedDay?.copy(fromCache = true, refreshError = message)
                    ?: throw PrayerDataException(message)
            }
            val page = try {
                val live = fetch(city)
                runCatching { writeCache(city, live) }
                settings.edit().remove("failure_at_${city.id}").remove("failure_message_${city.id}").apply()
                live
            } catch (error: Exception) {
                val message = readableError(error)
                settings.edit().putLong("failure_at_${city.id}", now).putString("failure_message_${city.id}", message).apply()
                return@synchronized cachedDay?.copy(fromCache = true, refreshError = message)
                    ?: throw PrayerDataException(message)
            }
            page.days[date] ?: throw unpublished()
        }
    }

    private data class Page(val fetchedAt: Long, val days: Map<LocalDate, PrayerDay>)

    private fun fetch(city: PrayerCity): Page {
        var address = URL(city.pageUrl)
        repeat(4) {
            val connection = (address.openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000; readTimeout = 7_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "text/html")
                setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9")
                setRequestProperty("User-Agent", "SadeCalendar/0.9 (personal calendar)")
            }
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location") ?: throw PrayerDataException("Vakit sayfası açılamadı. Yeniden dene.")
                    val next = URL(address, location)
                    if (next.protocol != "https" || next.host != OFFICIAL_HOST) throw PrayerDataException("Resmî vakit bağlantısı doğrulanamadı.")
                    address = next
                } else {
                    if (code != 200) throw PrayerDataException("Diyanet vakitleri şu an alınamıyor. Biraz sonra yeniden dene.")
                    if (!address.path.startsWith("/tr-TR/${city.prayerId}/")) throw PrayerDataException("Şehrin vakit sayfası doğrulanamadı.")
                    val body = connection.inputStream.use { stream ->
                        val bytes = stream.readBounded(MAX_HTML_BYTES + 1)
                        if (bytes.size > MAX_HTML_BYTES) throw PrayerDataException("Vakit tablosu beklenenden büyük. Yeniden dene.")
                        bytes.toString(Charsets.UTF_8)
                    }
                    val now = System.currentTimeMillis()
                    val rows = DiyanetPrayerTable.parse(body)
                    if (rows.isEmpty() || rows.size > 430) throw PrayerDataException("Resmî vakit tablosu doğrulanamadı. Daha sonra yeniden dene.")
                    return Page(now, rows.mapValues { (date, times) -> PrayerDay(city, date, times, now) })
                }
            } finally { connection.disconnect() }
        }
        throw PrayerDataException("Vakit sayfasına ulaşılamadı. Yeniden dene.")
    }

    private fun readCache(city: PrayerCity): Page? = synchronized(cacheLocks.getOrPut(city.id) { Any() }) {
        readCacheUnlocked(city)
    }

    private fun readCacheUnlocked(city: PrayerCity): Page? = runCatching {
        val file = AtomicFile(File(cacheDirectory, "${city.id}.json"))
        val bytes = file.openRead().use { it.readBounded(MAX_CACHE_BYTES + 1) }
        if (bytes.size > MAX_CACHE_BYTES) return null
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        if (root.getInt("version") != 2 || root.getInt("city") != city.id || root.getInt("prayerId") != city.prayerId || root.getString("source") != OFFICIAL_HOST) return null
        val fetched = root.getLong("fetchedAt")
        val rows = root.getJSONArray("days")
        if (rows.length() !in 1..430) return null
        val days = buildMap {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val date = LocalDate.parse(row.getString("date"))
                val values = row.getJSONArray("times")
                if (values.length() != Prayer.entries.size) return null
                val times = Prayer.entries.associateWith { prayer -> LocalTime.parse(values.getString(prayer.ordinal)) }
                if (!DiyanetPrayerTable.ordered(times)) return null
                put(date, PrayerDay(city, date, times, fetched, fromCache = true))
            }
        }
        Page(fetched, days)
    }.getOrNull()

    private fun writeCache(city: PrayerCity, page: Page) = synchronized(cacheLocks.getOrPut(city.id) { Any() }) {
        writeCacheUnlocked(city, page)
    }

    private fun writeCacheUnlocked(city: PrayerCity, page: Page) {
        cacheDirectory.mkdirs()
        val rows = JSONArray()
        page.days.toSortedMap().forEach { (date, day) ->
            rows.put(JSONObject().put("date", date.toString()).put("times", JSONArray(Prayer.entries.map { day.time(it).toString() })))
        }
        val body = JSONObject().put("version", 2).put("city", city.id).put("prayerId", city.prayerId).put("source", OFFICIAL_HOST)
            .put("fetchedAt", page.fetchedAt).put("days", rows).toString().toByteArray(Charsets.UTF_8)
        if (body.size > MAX_CACHE_BYTES) return
        val atomic = AtomicFile(File(cacheDirectory, "${city.id}.json"))
        val stream = atomic.startWrite()
        try { stream.write(body); atomic.finishWrite(stream) }
        catch (error: Exception) { atomic.failWrite(stream); throw error }
        synchronized(cachePruneLock) {
            cacheDirectory.listFiles()?.filter { it.name.matches(Regex("[0-9]+\\.json")) }
                ?.sortedByDescending { it.lastModified() }?.drop(6)?.forEach { it.delete() }
        }
    }

    private fun unpublished() = PrayerDataException("Bu tarihin resmî namaz vakti henüz yayımlanmamış. Daha yakın bir tarih seç.")

    companion object {
        const val SOURCE_LABEL = "Diyanet İşleri Başkanlığı · Resmî vakitler"
        private const val OFFICIAL_HOST = "namazvakitleri.diyanet.gov.tr"
        private const val MAX_HTML_BYTES = 1_000_000
        private const val MAX_CACHE_BYTES = 128_000
        private val locks = ConcurrentHashMap<Int, Any>()
        private val cacheLocks = ConcurrentHashMap<Int, Any>()
        private val cachePruneLock = Any()
        fun readableError(error: Throwable): String = if (error is PrayerDataException) error.message.orEmpty()
            else "Vakitler alınamadı. İnternet bağlantını kontrol edip yeniden dene."
    }
}

private fun InputStream.readBounded(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8_192)
    while (output.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - output.size()))
        if (read < 0) break
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

/** The public table contains an exact Gregorian date and six ordered clock columns. */
internal object DiyanetPrayerTable {
    private val locale = Locale.forLanguageTag("tr-TR")
    private val months = listOf("ocak", "şubat", "mart", "nisan", "mayıs", "haziran", "temmuz", "ağustos", "eylül", "ekim", "kasım", "aralık")
    private val table = Regex("<table\\b[^>]*>(.*?)</table>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val row = Regex("<tr\\b[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val cell = Regex("<t([dh])\\b[^>]*>(.*?)</t\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val datePattern = Regex("^([0-9]{1,2})\\s+(${months.joinToString("|")})\\s+([0-9]{4})(?:\\s|$)")
    private val clockPattern = Regex("[0-9]{2}:[0-9]{2}")
    private val headers = listOf("miladi tarih", "hicri tarih", "imsak", "güneş", "öğle", "ikindi", "akşam", "yatsı")

    fun parse(html: String): Map<LocalDate, Map<Prayer, LocalTime>> {
        val result = linkedMapOf<LocalDate, Map<Prayer, LocalTime>>()
        table.findAll(html).forEach { tableMatch ->
            val rows = row.findAll(tableMatch.groupValues[1]).map { cell.findAll(it.groupValues[1]).map { match -> clean(match.groupValues[2]) }.toList() }.toList()
            if (rows.none { it.map { value -> value.lowercase(locale) } == headers }) return@forEach
            rows.forEach inner@ { values ->
                if (values.size != 8) return@inner
                val date = datePattern.find(values[0].lowercase(locale)) ?: return@inner
                val localDate = runCatching { LocalDate.of(date.groupValues[3].toInt(), months.indexOf(date.groupValues[2]) + 1, date.groupValues[1].toInt()) }.getOrNull()
                    ?: throw PrayerDataException("Vakit tablosundaki tarih doğrulanamadı.")
                val clockCells = values.drop(2)
                if (clockCells.any { !clockPattern.matches(it) }) throw PrayerDataException("Vakit tablosundaki saatler doğrulanamadı.")
                val all = runCatching { clockCells.map(LocalTime::parse) }.getOrElse { throw PrayerDataException("Vakit tablosundaki saatler doğrulanamadı.") }
                if (all.zipWithNext().any { (a, b) -> !a.isBefore(b) }) throw PrayerDataException("Vakit sırası doğrulanamadı.")
                val times = mapOf(Prayer.SABAH to all[0], Prayer.GUNES to all[1], Prayer.OGLE to all[2], Prayer.IKINDI to all[3], Prayer.AKSAM to all[4], Prayer.YATSI to all[5])
                val previous = result.put(localDate, times)
                if (previous != null && previous != times) throw PrayerDataException("Resmî vakit tabloları birbiriyle uyuşmuyor. Daha sonra yeniden dene.")
            }
        }
        return result
    }

    fun ordered(times: Map<Prayer, LocalTime>): Boolean = Prayer.entries.mapNotNull(times::get).let {
        it.size == Prayer.entries.size && it.zipWithNext().all { (a, b) -> a.isBefore(b) }
    }

    private fun clean(text: String): String = text.replace(Regex("<[^>]+>"), " ")
        .replace(Regex("&#(x[0-9a-fA-F]+|[0-9]+);")) { match ->
            val token = match.groupValues[1]
            val code = if (token.startsWith("x")) token.drop(1).toIntOrNull(16) else token.toIntOrNull()
            code?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: " "
        }.replace("&nbsp;", " ").replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()
}
