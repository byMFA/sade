package dev.sade.core

import java.util.Locale
import java.util.UUID

/** A date-free daily list item. It never creates a calendar event or an alarm. */
data class RoutineItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val timeMinutes: Int? = null
) {
    val timeLabel: String?
        get() = timeMinutes?.let { String.format(Locale.ROOT, "%02d.%02d", it / 60, it % 60) }

    val inputText: String
        get() = listOfNotNull(timeLabel, title).joinToString(" ")
}

sealed interface RoutineParseResult {
    data class Success(val item: RoutineItem) : RoutineParseResult
    data class NeedsInput(val message: String) : RoutineParseResult
}

/** Keyboard-friendly shorthand such as "5.00 da kalkış" or simply "Kitap oku". */
object RoutineParser {
    private val locale = Locale.forLanguageTag("tr-TR")
    private val clock = Regex("^([0-9]+)\\s*[.:]\\s*([0-9]+)")
    private val incompleteClock = Regex("^[0-9]+\\s*[.:]")
    private val suffix = Regex("^['’]?\\s*(?:da|de|ta|te)(?=\\s|$)", RegexOption.IGNORE_CASE)

    fun parse(input: String): RoutineParseResult {
        if (input.length > 1000) return missing("Rutin çok uzun. Daha kısa yazabilirsin.")
        val text = input.trim().replace(Regex("\\s+"), " ")
        if (text.isBlank()) return missing("Rutinini yaz. Örneğin: 05.00 Kalkış.")
        val match = clock.find(text)
        var title = text
        var time: Int? = null
        if (match != null) {
            val hourText = match.groupValues[1]
            val minuteText = match.groupValues[2]
            val hour = hourText.toIntOrNull()
            val minute = minuteText.toIntOrNull()
            if (hourText.length !in 1..2 || minuteText.length != 2 || hour == null || minute == null || hour !in 0..23 || minute !in 0..59) {
                return missing("Saati 00.00–23.59 arasında yaz. Örneğin: 05.00 Kalkış.")
            }
            time = hour * 60 + minute
            title = text.substring(match.range.last + 1).trimStart()
                .replaceFirst(suffix, "")
                .trimStart(' ', '-', '–', '—', ',', ':', '.')
        } else if (incompleteClock.containsMatchIn(text)) {
            return missing("Saati 05.00 gibi yazıp yanına rutinini ekle.")
        }
        if (title.isBlank()) return missing("Saatin yanına rutinini yaz. Örneğin: 05.00 Kalkış.")
        if (title.length > 300) return missing("Rutin adı en fazla 300 karakter olabilir.")
        title = title.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
        return RoutineParseResult.Success(RoutineItem(title = title, timeMinutes = time))
    }

    private fun missing(message: String) = RoutineParseResult.NeedsInput(message)
}
