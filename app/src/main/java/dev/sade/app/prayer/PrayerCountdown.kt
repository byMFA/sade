package dev.sade.app.prayer

import dev.sade.core.Prayer

/** The next of the five prayers and a stable label for a system-rendered countdown. */
data class PrayerCountdown(
    val caption: String,
    val targetEpochMillis: Long,
    val nextPrayer: Prayer? = null,
) {
    /** Round up so a still-open minute is never presented as already finished. */
    fun remainingText(nowEpochMillis: Long): String {
        val millis = (targetEpochMillis - nowEpochMillis).coerceAtLeast(0L)
        val minutes = millis / 60_000L + if (millis % 60_000L == 0L) 0L else 1L
        val hours = minutes / 60L
        val remainder = minutes % 60L
        return when {
            hours == 0L -> "$minutes dk"
            remainder == 0L -> "$hours sa"
            else -> "$hours sa $remainder dk"
        }
    }

    companion object {
        /**
         * Uses published times only, skipping sunrise as a countdown target. The next
         * moment can supply tomorrow's Sabah when today's final prayer has already begun.
         * Missing tables never produce a guessed prayer time.
         */
        fun from(timeline: PrayerNoticeTimeline, nowEpochMillis: Long): PrayerCountdown? {
            if (timeline.daily.map { it.prayer }.toSet() != Prayer.entries.toSet()) return null
            val next = (timeline.daily + listOfNotNull(timeline.next))
                .filter { it.prayer != Prayer.GUNES && it.epochMillis > nowEpochMillis }
                .minByOrNull { it.epochMillis } ?: return null
            return PrayerCountdown("${next.prayer.label} vaktine", next.epochMillis, next.prayer)
        }
    }
}
