package dev.sade.app.prayer

import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class PrayerRefreshPolicyTest {
    private fun instant(text: String) = ZonedDateTime.parse(text).toInstant().toEpochMilli()

    @Test fun freshForTheCurrentTurkishDateDoesNotNeedAnotherNetworkRequest() {
        assertFalse(PrayerRefreshPolicy.needsRefresh(instant("2026-12-07T00:05:00+03:00"), instant("2026-12-07T23:59:00+03:00")))
    }

    @Test fun turkishMidnightRefreshesEvenWhenOnlyMinutesPassed() {
        assertTrue(PrayerRefreshPolicy.needsRefresh(instant("2026-12-07T23:55:00+03:00"), instant("2026-12-08T00:01:00+03:00")))
    }

    @Test fun utcMidnightWithinTheSameTurkishDateIsNotAnotherDailyRefresh() {
        assertFalse(PrayerRefreshPolicy.needsRefresh(instant("2026-12-06T23:55:00Z"), instant("2026-12-07T00:05:00Z")))
    }

    @Test fun missingOrFutureCacheTimestampsCannotCountAsTodayVerified() {
        val now = instant("2026-12-07T12:00:00+03:00")
        assertTrue(PrayerRefreshPolicy.needsRefresh(0, now))
        assertTrue(PrayerRefreshPolicy.needsRefresh(now + 3600_000L, now))
    }

    @Test fun offlineFailuresBackOffAndRecoverWhenClockMovesBackwards() {
        val now = instant("2026-12-07T12:00:00+03:00")
        assertTrue(PrayerRefreshPolicy.retryAllowed(0, now))
        assertFalse(PrayerRefreshPolicy.retryAllowed(now, now + 1000L))
        assertTrue(PrayerRefreshPolicy.retryAllowed(now, now + PrayerRefreshPolicy.RETRY_BACKOFF_MILLIS))
        assertTrue(PrayerRefreshPolicy.retryAllowed(now, now - 1000L))
    }
}
