package dev.sade.core

/** Priority changes reminder behavior and accent; chronological order always wins before priority. */
enum class EventPriority(val rank: Int, val label: String) {
    DEFAULT(0, "Varsayılan"), RED(3, "Kırmızı"), ORANGE(2, "Turuncu"), YELLOW(1, "Sarı");
    companion object {
        fun fromName(value: String?): EventPriority = entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: DEFAULT
    }
}
enum class ReminderKind { NOTIFICATION, ALARM }

data class ReminderRule(val id: String, val kind: ReminderKind, val minutesBefore: Int, val repeatMinutes: Int = 0)
data class ReminderProfile(
    val priority: EventPriority,
    val rules: List<ReminderRule>,
    val urgentBeforeMinutes: Int = 60,
    val colorArgb: Int? = null
)

object ReminderProfiles {
    const val MAX_RULES = 100
    const val MAX_MINUTES = 525_600
    const val MAX_COLORS = 10

    fun legacyColor(priority: EventPriority): Int? = when (priority) {
        EventPriority.DEFAULT -> null
        EventPriority.RED -> 0xFFBD433D.toInt()
        EventPriority.ORANGE -> 0xFFB65E1B.toInt()
        EventPriority.YELLOW -> 0xFFAA7D18.toInt()
    }

    fun default(priority: EventPriority, colorArgb: Int? = null): ReminderProfile = ReminderProfile(priority, listOf(
        ReminderRule("three-hours", ReminderKind.NOTIFICATION, 180),
        ReminderRule("one-hour", ReminderKind.NOTIFICATION, 60),
        ReminderRule("half-hour", ReminderKind.ALARM, 30),
    ), colorArgb = colorArgb)

    fun defaults(): List<ReminderProfile> = EventPriority.entries.map { default(it) }

    fun profile(priority: EventPriority, profiles: List<ReminderProfile>, colorArgb: Int? = null): ReminderProfile {
        val color = colorArgb ?: legacyColor(priority)
        val custom = color?.takeIf { it ushr 24 == 0xFF }?.let { argb ->
            profiles.lastOrNull { it.colorArgb == argb }
        }
        if (custom != null) return normalize(custom)
        val fallback = if (priority == EventPriority.DEFAULT && colorArgb != null) {
            EventPriority.entries.firstOrNull { legacyColor(it) == colorArgb } ?: priority
        } else priority
        return legacyProfile(fallback, profiles)
    }

    fun normalized(profiles: List<ReminderProfile>): List<ReminderProfile> {
        val byColor = linkedMapOf<Int, ReminderProfile>()
        for (profile in profiles) {
            val argb = profile.colorArgb ?: continue
            if (argb ushr 24 == 0xFF && (byColor.size < MAX_COLORS || argb in byColor)) {
                byColor[argb] = profile
            }
        }
        return EventPriority.entries.map { legacyProfile(it, profiles) } + byColor.values.map(::normalize)
    }

    private fun legacyProfile(priority: EventPriority, profiles: List<ReminderProfile>): ReminderProfile =
        normalize(profiles.lastOrNull { it.colorArgb == null && it.priority == priority } ?: default(priority))

    fun normalize(profile: ReminderProfile): ReminderProfile {
        val used = hashSetOf<String>()
        val rules = profile.rules.take(MAX_RULES).mapIndexed { index, rule ->
            val base = rule.id.trim().replace(Regex("[^A-Za-z0-9_-]"), "-").trim('-').take(48).ifBlank { "rule-${index + 1}" }
            var id = base
            var suffix = 2
            while (!used.add(id)) { id = "$base-${suffix++}" }
            rule.copy(id = id, minutesBefore = rule.minutesBefore.coerceIn(0, MAX_MINUTES), repeatMinutes = rule.repeatMinutes.coerceIn(0, MAX_MINUTES))
        }
        return profile.copy(rules = rules, urgentBeforeMinutes = profile.urgentBeforeMinutes.coerceIn(0, MAX_MINUTES))
    }
}

data class ReminderMoment(val rule: ReminderRule, val dueEpochMillis: Long) {
    /** Editing a saved rule must never collide with a deadline delivered for its old settings. */
    val token: String get() = "${rule.id}:${rule.kind.name}:${rule.minutesBefore}:${rule.repeatMinutes}:$dueEpochMillis"
}
data class ReminderAlarmWindow(val moment: ReminderMoment, val untilEpochMillis: Long)

/** One bounded, pure schedule supports editable leads and repetitions on both devices. */
object ProfileReminderPolicy {
    const val ALARM_BURST_MILLIS = 30_000L
    const val NOTIFICATION_GRACE_MILLIS = 30_000L
    private const val MINUTE = 60_000L
    private fun due(start: Long, rule: ReminderRule) = subtract(start, rule.minutesBefore.toLong() * MINUTE)
    private fun subtract(value: Long, amount: Long): Long = if (value < Long.MIN_VALUE + amount) Long.MIN_VALUE else value - amount
    private fun add(value: Long, amount: Long): Long = if (value > Long.MAX_VALUE - amount) Long.MAX_VALUE else value + amount

    private fun latest(start: Long, rule: ReminderRule, now: Long): ReminderMoment? {
        val first = due(start, rule)
        if (now < first) return null
        if (rule.repeatMinutes == 0) return ReminderMoment(rule, first)
        val interval = rule.repeatMinutes.toLong() * MINUTE
        val upper = minOf(now, start)
        if (upper < first) return null
        val elapsed = if (upper >= 0 && first < upper - Long.MAX_VALUE) Long.MAX_VALUE else upper - first
        val index = elapsed / interval
        return ReminderMoment(rule, add(first, index * interval))
    }

    private fun next(start: Long, rule: ReminderRule, now: Long): ReminderMoment? {
        val first = due(start, rule)
        if (first > now) return ReminderMoment(rule, first)
        if (rule.repeatMinutes == 0 || now >= start) return null
        val interval = rule.repeatMinutes.toLong() * MINUTE
        val elapsed = if (now >= 0 && first < now - Long.MAX_VALUE) Long.MAX_VALUE else now - first
        val index = elapsed / interval + 1
        if (index > Long.MAX_VALUE / interval) return null
        val next = add(first, index * interval)
        return next.takeIf { it > now && it <= start }?.let { ReminderMoment(rule, it) }
    }

    /** Catch up at most once per rule, never replay every missed repeat after a restart. */
    fun notificationMomentsAt(startEpochMillis: Long, profile: ReminderProfile, nowEpochMillis: Long): List<ReminderMoment> {
        if (nowEpochMillis >= add(startEpochMillis, NOTIFICATION_GRACE_MILLIS)) return emptyList()
        return ReminderProfiles.normalize(profile).rules.filter { it.kind == ReminderKind.NOTIFICATION }
            .mapNotNull { latest(startEpochMillis, it, nowEpochMillis) }
    }
    fun nextNotificationEpoch(startEpochMillis: Long, profile: ReminderProfile, nowEpochMillis: Long): Long? =
        ReminderProfiles.normalize(profile).rules.filter { it.kind == ReminderKind.NOTIFICATION }
            .mapNotNull { next(startEpochMillis, it, nowEpochMillis)?.dueEpochMillis }.minOrNull()

    fun alarmWindowAt(startEpochMillis: Long, endEpochMillis: Long, profile: ReminderProfile, nowEpochMillis: Long): ReminderAlarmWindow? {
        if (nowEpochMillis >= endEpochMillis) return null
        return ReminderProfiles.normalize(profile).rules.filter { it.kind == ReminderKind.ALARM }.mapNotNull { rule ->
            val moment = latest(startEpochMillis, rule, nowEpochMillis) ?: return@mapNotNull null
            val end = if (rule.repeatMinutes == 0) endEpochMillis else minOf(add(moment.dueEpochMillis, ALARM_BURST_MILLIS), endEpochMillis)
            if (nowEpochMillis < end) ReminderAlarmWindow(moment, end) else null
        }.maxByOrNull { it.untilEpochMillis }
    }
    /** Next audible START only. Burst ends are provided separately by nextBoundaryEpoch. */
    fun nextAlarmEpoch(startEpochMillis: Long, endEpochMillis: Long, profile: ReminderProfile, nowEpochMillis: Long): Long? {
        if (nowEpochMillis >= endEpochMillis) return null
        return ReminderProfiles.normalize(profile).rules.filter { it.kind == ReminderKind.ALARM }
            .mapNotNull { next(startEpochMillis, it, nowEpochMillis)?.dueEpochMillis }
            .filter { it < endEpochMillis }.minOrNull()
    }
    fun urgentEpoch(startEpochMillis: Long, profile: ReminderProfile): Long =
        subtract(startEpochMillis, profile.urgentBeforeMinutes.coerceIn(0, ReminderProfiles.MAX_MINUTES).toLong() * MINUTE)
    fun nextBoundaryEpoch(startEpochMillis: Long, endEpochMillis: Long, profile: ReminderProfile, nowEpochMillis: Long): Long? =
        listOfNotNull(nextNotificationEpoch(startEpochMillis, profile, nowEpochMillis), nextAlarmEpoch(startEpochMillis, endEpochMillis, profile, nowEpochMillis),
            alarmWindowAt(startEpochMillis, endEpochMillis, profile, nowEpochMillis)?.untilEpochMillis,
            urgentEpoch(startEpochMillis, profile), startEpochMillis, endEpochMillis).filter { it > nowEpochMillis }.minOrNull()
}

/** The spoken final color chooses a profile without leaking its keyword into the saved title. */
data class PriorityCommand(val command: String, val priority: EventPriority)
object EventPriorityCommands {
    private val colors = mapOf("kırmızı" to EventPriority.RED, "turuncu" to EventPriority.ORANGE,
        "sarı" to EventPriority.YELLOW, "varsayılan" to EventPriority.DEFAULT)
    private val trailing = Regex("(?i)(?:^|\\s+)(?:(?:renk|rengi|profil|profili|öncelik|önceliği)\\s+)?(kırmızı|turuncu|sarı|varsayılan)(?:\\s+(?:olsun|yap|seç))?(?=\\s*(?:(?:takvimime|takvime)\\s+)?(?:ekle|kaydet|oluştur|planla|hatırlat)?[.!?]*$)")
    fun extract(command: String): PriorityCommand {
        val prepared = command.trim()
        val normalized = prepared.lowercase(java.util.Locale.forLanguageTag("tr-TR"))
        val match = trailing.find(normalized) ?: return PriorityCommand(prepared, EventPriority.DEFAULT)
        val cleaned = prepared.removeRange(match.range).replace(Regex("\\s+"), " ").trim()
        return PriorityCommand(cleaned, colors.getValue(match.groupValues[1]))
    }
}
