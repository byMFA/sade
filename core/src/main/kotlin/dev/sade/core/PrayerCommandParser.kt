package dev.sade.core

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

enum class Prayer(val label: String) {
    SABAH("Sabah"), GUNES("Güneş"), OGLE("Öğle"), IKINDI("İkindi"), AKSAM("Akşam"), YATSI("Yatsı")
}

sealed interface PrayerCommandResult {
    data object NotPrayer : PrayerCommandResult
    data class NeedsInput(val message: String) : PrayerCommandResult
    data class Request(
        val prayer: Prayer,
        val date: LocalDate,
        val explicitDate: Boolean,
        val title: String,
        val durationMinutes: Int,
        val offsetMinutes: Int,
        val priority: EventPriority = EventPriority.DEFAULT,
    ) : PrayerCommandResult {
        /** The caller supplies the published time for this exact city/date/prayer. */
        fun resolve(prayerTime: LocalTime, zone: ZoneId, now: ZonedDateTime): ParseResult {
            if (offsetMinutes !in -1440..1440 || durationMinutes !in 1..1440)
                return ParseResult.NeedsInput("Süre ve vakit farkı 24 saatten fazla olamaz.")
            val local = try { LocalDateTime.of(date, prayerTime).plusMinutes(offsetMinutes.toLong()) }
                catch (_: DateTimeException) { return ParseResult.NeedsInput("Bu tarih ve vakit geçerli değil.") }
            if (zone.rules.getValidOffsets(local).isEmpty())
                return ParseResult.NeedsInput("Bu saat, saat dilimi değişikliği nedeniyle mevcut değil. Başka bir vakit seç.")
            val start = local.atZone(zone)
            if (!start.isAfter(now)) return ParseResult.NeedsInput("Bu namaz vakti ve plan saati geçmişte kaldı. Yarın veya başka bir gün söyle.")
            return ParseResult.Success(CalendarEvent(title = title, startEpochMillis = start.toInstant().toEpochMilli(), durationMinutes = durationMinutes, priority = priority))
        }
    }
}

/** A prayer reference is parsed without network access; published city times are resolved by the app. */
class PrayerCommandParser {
    private val locale = Locale.forLanguageTag("tr-TR")
    private val names = mapOf("sabah" to Prayer.SABAH, "öğle" to Prayer.OGLE, "öğlen" to Prayer.OGLE,
        "ikindi" to Prayer.IKINDI, "akşam" to Prayer.AKSAM, "yatsı" to Prayer.YATSI,
        "güneş" to Prayer.GUNES, "güneş doğuşu" to Prayer.GUNES, "güneşin doğuşu" to Prayer.GUNES,
        "gün doğumu" to Prayer.GUNES, "gündoğumu" to Prayer.GUNES)
    private val units = listOf("sıfır", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz")
    private val numbers = buildMap<String, Int> {
        units.forEachIndexed { i, value -> put(value, i) }
        listOf("on", "yirmi", "otuz", "kırk", "elli").forEachIndexed { index, tens ->
            put(tens, (index + 1) * 10)
            units.drop(1).forEachIndexed { i, unit -> put("$tens $unit", (index + 1) * 10 + i + 1) }
        }
    }
    private val numberPattern = "(?:[0-9]+|${numbers.keys.sortedByDescending(String::length).joinToString("|") { Regex.escape(it) }})"
    private val namePattern = names.keys.sortedByDescending(String::length).joinToString("|")
    private val phrase = Regex("\\b($namePattern)(?:'?(?:tan|dan|den|ten|ndan|nden))?(?:\\s+(?:namaz(?:ından|ının|dan|ı)?|ezan(?:ından|ının|dan|ı)?|vakt(?:inden|inde|i)?))?\\s+(?:($numberPattern)\\s+(dakika|dk|saat)\\s+)?(sonra|önce)(?:sında|sinde|sı|si)?\\b")
    private val exactPhrase = Regex("\\b($namePattern)(?:'?(?:nda|nde)|\\s+(?:vaktinde|vakti|saatinde|zamanında|namazında|ezanında|doğarken|doğduğunda))\\b")
    private val dateMention = Regex("\\b(?:bugün|yarın|öbür gün|öteki gün|yarından sonraki gün|pazartesi|salı|çarşamba|perşembe|cuma|cumartesi|pazar)(?:'?(?:ye|ya|de|da|te|ta|e|a))?\\b|\\b[0-9]{1,3} gün sonra\\b|\\b[0-9]{1,2}\\s+(?:ocak|şubat|mart|nisan|mayıs|haziran|temmuz|ağustos|eylül|ekim|kasım|aralık)\\b|(?<![0-9])[0-9]{1,2}[./][0-9]{1,2}[./][0-9]{4}(?![0-9])")
    private val periods = listOf("öğleden sonra", "akşam", "sabah", "öğlen", "gece")

    fun parse(command: String, now: ZonedDateTime = ZonedDateTime.now()): PrayerCommandResult {
        if (command.length > 2000) return PrayerCommandResult.NeedsInput("Komut çok uzun. Daha kısa bir etkinlik söyle.")
        var text = command.lowercase(locale).replace('’', '\'').replace(Regex("\\s+"), " ").trim()
        val relativeMatches = phrase.findAll(text).toList()
        val exactMatches = exactPhrase.findAll(text).filter { exact ->
            relativeMatches.none { relative -> exact.range.first <= relative.range.last && relative.range.first <= exact.range.last }
        }.toList()
        if (relativeMatches.isEmpty() && exactMatches.isEmpty()) {
            val unqualified = Regex("\\b(?:namaz(?:ından|dan|ı)?|ezan(?:ından|dan|ı)?)\\s+(?:$numberPattern\\s+(?:dakika|dk|saat)\\s+)?(?:sonra|önce|vaktinde)\\b")
            return if (unqualified.containsMatchIn(text)) PrayerCommandResult.NeedsInput("Hangi vakit? Sabah, güneş, öğle, ikindi, akşam veya yatsı diyebilirsin.")
                else PrayerCommandResult.NotPrayer
        }
        if (relativeMatches.size + exactMatches.size != 1) return PrayerCommandResult.NeedsInput("Birden fazla vakit duydum. Tek bir vakit söyle.")
        val exact = exactMatches.isNotEmpty()
        val match = (if (exact) exactMatches else relativeMatches).single()
        val prayer = names.getValue(match.groupValues[1])
        val offset = if (exact) 0 else {
            val amountText = match.groupValues[2]
            val amount = if (amountText.isBlank()) 15L else amountText.toLongOrNull() ?: numbers[amountText]?.toLong()
                ?: return PrayerCommandResult.NeedsInput("Vakit farkı anlaşılamadı. Örneğin 15 dakika sonra diyebilirsin.")
            val minutes = amount * if (match.groupValues[3] == "saat") 60L else 1L
            if (amount < 0 || amount > 1440 || minutes !in 0L..1440L)
                return PrayerCommandResult.NeedsInput("Vakit farkı 0 dakika ile 24 saat arasında olmalı.")
            minutes.toInt() * if (match.groupValues[4] == "önce") -1 else 1
        }
        text = text.removeRange(match.range).replace(Regex("\\s+"), " ").trim()
        // An additional absolute clock cannot silently override the prayer reference.
        if (Regex("\\bsaat\\s+(?:[0-9]|$numberPattern)|\\b(?:sabah|akşam|öğlen|gece)\\s+(?:[0-9]|$numberPattern)").containsMatchIn(text))
            return PrayerCommandResult.NeedsInput("Namaz vaktiyle birlikte başka bir saat duydum. Tek bir saat veya vakit söyle.")
        val explicitDate = dateMention.containsMatchIn(text)
        // Preserve words such as 'akşam yemeği' in the title. Date/duration/title validation is
        // shared with the normal parser; UTC avoids using a synthetic time in a local DST gap.
        val protected = periods.mapIndexed { index, period -> period to "zzprayerperiod${('a'.code + index).toChar()}zz" }
        protected.forEach { (period, token) -> text = text.replace(Regex("\\b${Regex.escape(period)}\\b"), token) }
        val canonical = "${if (explicitDate) "" else "bugün "}23:59 $text"
        val grammarNow = now.toLocalDate().atStartOfDay(ZoneOffset.UTC)
        val fallback = when {
            prayer == Prayer.GUNES -> "Güneş doğuşu"
            exact -> "${prayer.label} vakti"
            else -> null
        }
        return when (val parsed = TurkishEventParser().parse(canonical, grammarNow, fallback)) {
            is ParseResult.NeedsInput -> PrayerCommandResult.NeedsInput(parsed.message)
            is ParseResult.Success -> {
                var title = parsed.event.title
                protected.forEach { (period, token) -> title = title.replace(token, period, ignoreCase = true) }
                title = title.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
                PrayerCommandResult.Request(prayer, java.time.Instant.ofEpochMilli(parsed.event.startEpochMillis).atZone(ZoneOffset.UTC).toLocalDate(),
                    explicitDate, title, parsed.event.durationMinutes, offset, parsed.event.priority)
            }
        }
    }
}
