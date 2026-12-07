package dev.sade.app.prayer

import android.content.Context
import dev.sade.core.ParseResult
import dev.sade.core.PrayerCommandParser
import dev.sade.core.PrayerCommandResult
import dev.sade.core.TurkishEventParser
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Blocking only for a prayer-relative command; callers must use their existing IO worker. */
class EventCommandResolver(context: Context) {
    private val repository = PrayerRepository(context)

    fun parse(command: String, now: ZonedDateTime = ZonedDateTime.now()): ParseResult {
        val cityNow = now.withZoneSameInstant(PrayerZone)
        return when (val parsed = PrayerCommandParser().parse(command, cityNow)) {
            PrayerCommandResult.NotPrayer -> TurkishEventParser().parse(command, now)
            is PrayerCommandResult.NeedsInput -> ParseResult.NeedsInput(parsed.message)
            is PrayerCommandResult.Request -> {
                val city = repository.selectedCity()
                    ?: return ParseResult.NeedsInput("Önce Ezan şehri bölümünden şehrini seç. Sonra planını yeniden söyle.")
                try {
                    var request: PrayerCommandResult.Request = parsed
                    var day = repository.getDay(city, request.date)
                    var result = request.resolve(day.time(request.prayer), day.zone, now)
                    var attempts = 0
                    while (result is ParseResult.NeedsInput && !request.explicitDate && attempts < 2) {
                        attempts++
                        request = request.copy(date = request.date.plusDays(1))
                        day = repository.getDay(city, request.date)
                        result = request.resolve(day.time(request.prayer), day.zone, now)
                    }
                    if (repository.selectedCity()?.id != city.id)
                        return ParseResult.NeedsInput("Ezan şehri değişti. Planını yeni şehrine göre yeniden söyle.")
                    when (result) {
                        is ParseResult.NeedsInput -> result
                        is ParseResult.Success -> result.copy(event = result.event.copy(note = "${city.displayName} · ${request.prayer.label} ${day.time(request.prayer).format(clock)} · ${if (request.offsetMinutes >= 0) "+" else ""}${request.offsetMinutes} dakika · Diyanet${if (city.usesProvinceTimes) " · ${city.basisLabel}" else ""}"))
                    }
                } catch (error: Exception) {
                    ParseResult.NeedsInput(PrayerRepository.readableError(error))
                }
            }
        }
    }
    companion object { private val clock = DateTimeFormatter.ofPattern("HH.mm") }
}
