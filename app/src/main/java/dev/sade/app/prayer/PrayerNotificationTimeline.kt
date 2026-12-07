package dev.sade.app.prayer

import dev.sade.core.Prayer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class PrayerNoticeMoment(val prayer: Prayer, val date: LocalDate, val time: LocalTime, val epochMillis: Long)

data class PrayerNoticeTimeline(
    val date: LocalDate,
    val daily: List<PrayerNoticeMoment>,
    val current: PrayerNoticeMoment?,
    val next: PrayerNoticeMoment?,
    val nextBoundaryEpochMillis: Long,
)

/** Published clocks are never borrowed from another Gregorian day. */
object PrayerNotificationTimeline {
    fun build(days: Map<LocalDate, Map<Prayer, LocalTime>>, nowEpochMillis: Long,
              zone: ZoneId = ZoneId.of("Europe/Istanbul")): PrayerNoticeTimeline {
        val date = Instant.ofEpochMilli(nowEpochMillis).atZone(zone).toLocalDate()
        val midnight = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val daily = moments(date, days[date], zone)
        if (daily.size != Prayer.entries.size) return PrayerNoticeTimeline(date, emptyList(), null, null,
            minOf(midnight, nowEpochMillis + 30 * 60_000L))
        val nearby = (moments(date.minusDays(1), days[date.minusDays(1)], zone) + daily +
            moments(date.plusDays(1), days[date.plusDays(1)], zone)).sortedBy { it.epochMillis }
        val current = nearby.lastOrNull { it.epochMillis <= nowEpochMillis }
        val next = nearby.firstOrNull { it.epochMillis > nowEpochMillis }
        return PrayerNoticeTimeline(date, daily, current, next, minOf(midnight, next?.epochMillis ?: midnight))
    }

    fun nextDailyRefresh(nowEpochMillis: Long, zone: ZoneId = ZoneId.of("Europe/Istanbul")): Long =
        Instant.ofEpochMilli(nowEpochMillis).atZone(zone).toLocalDate().plusDays(1)
            .atTime(0, 5).atZone(zone).toInstant().toEpochMilli()

    private fun moments(date: LocalDate, times: Map<Prayer, LocalTime>?, zone: ZoneId): List<PrayerNoticeMoment> =
        if (times == null || Prayer.entries.any { it !in times }) emptyList()
        else Prayer.entries.map { prayer ->
            val time = times.getValue(prayer)
            PrayerNoticeMoment(prayer, date, time, date.atTime(time).atZone(zone).toInstant().toEpochMilli())
        }
}
