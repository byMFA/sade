package dev.sade.core

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Deterministic Turkish grammar with same-day AM/PM disambiguation for unqualified hours. */
class TurkishEventParser {
    private val locale = Locale.forLanguageTag("tr-TR")
    private val months = listOf("ocak", "şubat", "mart", "nisan", "mayıs", "haziran", "temmuz", "ağustos", "eylül", "ekim", "kasım", "aralık")
    private val weekdays = listOf("pazartesi", "salı", "çarşamba", "perşembe", "cuma", "cumartesi", "pazar")
    private val numbers = buildMap {
        val units = listOf("sıfır", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz")
        units.forEachIndexed { i, s -> put(s, i) }
        listOf("on", "yirmi", "otuz", "kırk", "elli").forEachIndexed { index, tens ->
            put(tens, (index + 1) * 10)
            units.drop(1).forEachIndexed { i, unit -> put("$tens $unit", (index + 1) * 10 + i + 1) }
        }
    }
    private val quarterHours = buildMap<String, Int> {
        val accusative = mapOf("sıfır" to "sıfırı", "bir" to "biri", "iki" to "ikiyi", "üç" to "üçü", "dört" to "dördü", "beş" to "beşi", "altı" to "altıyı", "yedi" to "yediyi", "sekiz" to "sekizi", "dokuz" to "dokuzu", "on" to "onu", "yirmi" to "yirmiyi")
        val dative = mapOf("sıfır" to "sıfıra", "bir" to "bire", "iki" to "ikiye", "üç" to "üçe", "dört" to "dörde", "beş" to "beşe", "altı" to "altıya", "yedi" to "yediye", "sekiz" to "sekize", "dokuz" to "dokuza", "on" to "ona", "yirmi" to "yirmiye")
        numbers.filterValues { it <= 23 }.forEach { (name, value) ->
            val last = name.substringAfterLast(' ')
            val prefix = if (' ' in name) name.substringBeforeLast(' ') + " " else ""
            put(prefix + accusative.getValue(last), value)
            put(prefix + dative.getValue(last), value)
        }
    }
    private val numberPattern = numbers.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private val number = "(?:[0-9]{1,2}|$numberPattern)"
    private val hourEnding = "(?:te|ta|de|da|ye|ya|yi|yı|yü|yu|e|a|i|ı|u|ü)"
    private val suffix = "(?:['’]?\\s*$hourEnding)?"
    private val periodRegex = Regex("\\b(öğleden sonra|akşam|sabah|öğlen|gece)(?:leyin)?\\b")
    private val alarmCommand = Regex("\\b(?:alarm(?:ı|i|ını|ini|a)?\\s+(?:kur|ayarla)(?:ar\\s+mısın|abilir misin)?)[.!?]*$")

    fun parse(command: String, now: ZonedDateTime = ZonedDateTime.now(), fallbackTitle: String? = null): ParseResult {
        if (command.length > 2000) return missing("Komut çok uzun. Daha kısa bir etkinlik söyle.")
        val priorityCommand = EventPriorityCommands.extract(command)
        if (EventPriorityCommands.extract(priorityCommand.command).command != priorityCommand.command)
            return missing("Birden fazla öncelik rengi duydum. Tek bir renk söyle.")
        var text = priorityCommand.command.lowercase(locale).replace('’', '\'').replace(Regex("\\s+"), " ").trim()
        if (text.isBlank()) return missing("Bir etkinlik söyle. Örneğin: yarın saat 13'te basket antrenmanı.")
        if (Regex("\\b(her|haftalık|aylık|günlük|tekrarla)\\b").containsMatchIn(text))
            return missing("Önce tek bir tarih ve saat söyle. Sonra etkinlikteki ‘Her hafta tekrarla’ düğmesini açabilirsin.")
        if (Regex("\\b(sil|iptal|kaldır)\\b").containsMatchIn(text))
            return missing("Silmek için takvimdeki etkinliğe dokun.")

        var date: LocalDate? = null
        var weekdayDate = false
        fun remove(match: MatchResult) { text = text.removeRange(match.range).replace(Regex("\\s+"), " ").trim() }

        // Parse explicit dates first so the numbers cannot be interpreted as a clock time.
        val fullNumeric = Regex("(?<![0-9])([0-9]{1,2})[./]([0-9]{1,2})[./]([0-9]{4})(?:'?(?:te|ta|de|da))?(?![0-9])").find(text)
        val monthDate = Regex("\\b([0-9]{1,2})\\s+(${months.joinToString("|")})(?:'?(?:ta|te|da|de|ın|in|un|ün))?(?:\\s+([0-9]{4}))?\\b").find(text)
        try {
            when {
                fullNumeric != null -> {
                    date = LocalDate.of(fullNumeric.groupValues[3].toInt(), fullNumeric.groupValues[2].toInt(), fullNumeric.groupValues[1].toInt())
                    remove(fullNumeric)
                }
                monthDate != null -> {
                    date = LocalDate.of(monthDate.groupValues[3].toIntOrNull() ?: now.year, months.indexOf(monthDate.groupValues[2]) + 1, monthDate.groupValues[1].toInt())
                    remove(monthDate)
                }
                else -> {
                    val relative = Regex("\\b(öbür gün|öteki gün|yarından sonraki gün|yarın|bugün)(?:'?(?:e|a|de|da))?\\b").find(text)
                    val dayCount = Regex("\\b([0-9]{1,3}) gün sonra\\b").find(text)
                    val weekday = Regex("\\b(?:(gelecek|önümüzdeki|bu)\\s+)?(${weekdays.sortedByDescending { it.length }.joinToString("|")})(?:'?(?:ye|ya|de|da|te|ta))?\\b").find(text)
                    when {
                        relative != null -> {
                            date = now.toLocalDate().plusDays(when (relative.groupValues[1]) { "bugün" -> 0L; "yarın" -> 1L; else -> 2L })
                            remove(relative)
                        }
                        dayCount != null -> { date = now.toLocalDate().plusDays(dayCount.groupValues[1].toLong()); remove(dayCount) }
                        weekday != null -> {
                            val day = DayOfWeek.of(weekdays.indexOf(weekday.groupValues[2]) + 1)
                            val explicitlyNext = weekday.groupValues[1] in listOf("gelecek", "önümüzdeki")
                            date = now.toLocalDate().with(if (explicitlyNext) TemporalAdjusters.next(day) else TemporalAdjusters.nextOrSame(day))
                            weekdayDate = !explicitlyNext
                            remove(weekday)
                        }
                    }
                }
            }
        } catch (_: DateTimeException) { return missing("Bu tarih geçerli değil. Gün, ay ve yılı kontrol et.") }
        if (date == null) {
            if (alarmCommand.containsMatchIn(text) || periodRegex.containsMatchIn(text)) date = now.toLocalDate()
            else return missing("Hangi gün? Örneğin yarın, pazartesi veya 12 Aralık diyebilirsin.")
        }
        val remainingDate = Regex("\\b(?:bugün|yarın|öbür gün|öteki gün|yarından sonraki gün|${weekdays.joinToString("|")})\\b|\\b[0-9]{1,2}\\s+(?:${months.joinToString("|")})\\b|[0-9]{1,2}[./][0-9]{1,2}[./][0-9]{4}|\\b[0-9]{1,3} gün sonra\\b")
        if (remainingDate.containsMatchIn(text)) return missing("Birden fazla tarih duydum. Tek bir gün söyle.")

        var duration = 60
        val durationRegex = Regex("\\b((?:[0-9]+|$numberPattern))\\s+(dakika|saat)(?:lik|lık|luk|lük)?(?:\\s+sürecek)?\\b")
        val durationMatch = durationRegex.find(text)
        if (durationMatch != null) {
            val requestedDuration = value(durationMatch.groupValues[1]).toLong() * if (durationMatch.groupValues[2] == "saat") 60 else 1
            if (requestedDuration !in 1L..1440L) return missing("Süre 1 dakika ile 24 saat arasında olmalı.")
            duration = requestedDuration.toInt()
            remove(durationMatch)
            if (durationRegex.containsMatchIn(text)) return missing("Birden fazla süre duydum. Tek bir süre söyle.")
        }
        val periodMatch = periodRegex.find(text)
        val period = periodMatch?.groupValues?.get(1)
        if (periodMatch != null) remove(periodMatch)
        if (periodRegex.containsMatchIn(text)) return missing("Birden fazla zaman aralığı duydum. Tek bir saat söyle.")

        var hour: Int? = null
        var minute = 0
        val clockRegex = Regex("(?<![0-9])([0-9]{1,2})[:.]([0-9]{2})(?:'?(?:te|ta|de|da)\\b|\\s+(?:te|ta|de|da)\\b)?(?![0-9])")
        val clock = clockRegex.find(text)
        val quarterPattern = quarterHours.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        val quarterRegex = Regex("\\b(?:saat\\s+)?($quarterPattern|[0-9]{1,2}'?(?:ye|ya|yi|yı|yü|yu|e|a|i|ı|u|ü)?)\\s+çeyrek\\s+(geçe|kala)\\b")
        val quarterClock = quarterRegex.find(text)
        // Covers both 'saat on üçte' and 'on üçte', including half hours.
        val wordClockRegex = Regex("\\b(?:saat\\s+)?($number)(?:\\s+(buçuk|çeyrek))['’]?\\s*(?:te|ta|de|da)?\\b")
        val wordClock = wordClockRegex.find(text)
        val markedClockRegex = Regex("\\b(?:saat\\s+($number)$suffix|($number)['’]?\\s*$hourEnding)\\b")
        val markedClock = markedClockRegex.find(text)
        val periodClock = if (period != null || alarmCommand.containsMatchIn(text)) Regex("\\b($number)\\b").find(text) else null
        when {
            quarterClock != null -> {
                val token = quarterClock.groupValues[1]
                hour = quarterHours[token] ?: token.takeWhile { it.isDigit() }.toIntOrNull() ?: -1
                if (hour !in 0..23) return missing("Saat geçerli değil. 00.00 ile 23.59 arasında bir saat söyle.")
                if (quarterClock.groupValues[2] == "kala") { hour = (hour + 23) % 24; minute = 45 } else minute = 15
                remove(quarterClock)
            }
            clock != null -> { hour = clock.groupValues[1].toInt(); minute = clock.groupValues[2].toInt(); remove(clock) }
            wordClock != null -> { hour = value(wordClock.groupValues[1]); minute = if (wordClock.groupValues[2] == "buçuk") 30 else 15; remove(wordClock) }
            markedClock != null -> { hour = value(markedClock.groupValues[1].ifBlank { markedClock.groupValues[2] }); remove(markedClock) }
            periodClock != null -> { hour = value(periodClock.groupValues[1]); remove(periodClock) }
        }
        if (quarterRegex.containsMatchIn(text) || clockRegex.containsMatchIn(text) || wordClockRegex.containsMatchIn(text) || markedClockRegex.containsMatchIn(text)) return missing("Birden fazla saat duydum. Tek bir saat söyle.")
        if (hour == null) return missing("Saat kaçta? Örneğin saat 13'te veya akşam sekizde diyebilirsin.")
        if (hour !in 0..23 || minute !in 0..59) return missing("Saat geçerli değil. 00.00 ile 23.59 arasında bir saat söyle.")
        val rawHourToken = when {
            quarterClock != null -> quarterClock.groupValues[1].takeWhile { it.isDigit() }
            wordClock != null -> wordClock.groupValues[1]
            markedClock != null -> markedClock.groupValues[1].ifBlank { markedClock.groupValues[2] }
            else -> periodClock?.groupValues?.get(1).orEmpty()
        }
        val ambiguousHour = clock == null && hour in 1..12 && !(rawHourToken.length == 2 && rawHourToken.startsWith('0'))
        when (period) {
            "akşam", "öğleden sonra" -> if (hour in 1..11) hour += 12
            "öğlen" -> if (hour in 1..10) hour += 12
            "sabah" -> if (hour == 12) hour = 0
            "gece" -> { if (hour == 12) hour = 0; if (hour in 6..11) hour += 12 }
        }
        val alarmRequested = alarmCommand.containsMatchIn(text)
        text = text.replace(alarmCommand, "").replace(Regex("\\bsaat\\b"), " ")
            .replace(Regex("\\b(?:takvimime|takvime)\\s+(?:ekle|kaydet|işle)(?:r?\\s+mısın|yebilir misin)?[.!?]*$"), "")
            .replace(Regex("\\b(?:etkinlik\\s+)?(?:ekle|kaydet|oluştur|planla|hatırlat)(?:r?\\s+mısın|yebilir misin)?[.!?]*$"), "")
            .replace(Regex("\\b(?:tarihinde|günü|gününe)\\b"), " ")
            .replace(Regex("\\s+"), " ").trim(' ', ',', '.', ':', ';', '\'', '!', '?')
        if (text.isBlank() && alarmRequested) text = "alarm"
        if (text.isBlank()) text = fallbackTitle?.trim().orEmpty()
        if (text.isBlank()) return missing("Etkinliğin adı ne? Örneğin basket antrenmanı diyebilirsin.")
        if (text.length > 300) return missing("Etkinlik adı çok uzun. 300 karakterden kısa bir ad söyle.")
        var local = LocalDateTime.of(date, LocalTime.of(hour, minute))
        if (date == now.toLocalDate() && !weekdayDate && period == null && ambiguousHour) {
            val baseHour = hour % 12
            listOf(baseHour, baseHour + 12).map { LocalDateTime.of(date, LocalTime.of(it, minute)) }
                .firstOrNull { it.atZone(now.zone).isAfter(now) }?.let { local = it }
        }
        if (weekdayDate && !local.atZone(now.zone).isAfter(now)) local = local.plusWeeks(1)
        if (now.zone.rules.getValidOffsets(local).isEmpty()) return missing("Bu saat, saat dilimi değişikliği nedeniyle mevcut değil. Başka bir saat seç.")
        val start = local.atZone(now.zone)
        if (!start.isAfter(now)) return missing("Bu tarih ve saat geçmişte kaldı. İleri bir zaman söyle.")
        val title = text.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
        return ParseResult.Success(CalendarEvent(title = title, startEpochMillis = start.toInstant().toEpochMilli(), durationMinutes = duration, priority = priorityCommand.priority))
    }

    private fun value(text: String): Int = text.toIntOrNull() ?: numbers[text] ?: -1
    private fun missing(message: String): ParseResult = ParseResult.NeedsInput(message)
}
