package dev.sade.app.prayer

import java.time.Instant

/** A refresh belongs to a Turkish calendar date, not a rolling 24-hour interval. */
object PrayerRefreshPolicy {
    const val RETRY_BACKOFF_MILLIS = 15 * 60_000L
    fun needsRefresh(fetchedAt: Long, nowEpochMillis: Long): Boolean =
        fetchedAt <= 0L || fetchedAt > nowEpochMillis + 300_000L ||
            Instant.ofEpochMilli(fetchedAt).atZone(PrayerZone).toLocalDate() !=
            Instant.ofEpochMilli(nowEpochMillis).atZone(PrayerZone).toLocalDate()

    fun retryAllowed(lastFailureAt: Long, nowEpochMillis: Long): Boolean =
        lastFailureAt <= 0L || nowEpochMillis < lastFailureAt ||
            nowEpochMillis - lastFailureAt >= RETRY_BACKOFF_MILLIS
}
