package dev.sade.app.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import dev.sade.app.MainActivity
import dev.sade.app.R
import dev.sade.app.data.EventStore
import dev.sade.app.widget.SadeWidgetProvider
import dev.sade.app.wear.WearSync
import dev.sade.core.CompanionReminderPolicy
import dev.sade.core.CompanionReminderSnapshot
import dev.sade.core.CalendarEvent
import dev.sade.core.EventOccurrence
import dev.sade.core.ReminderPolicy
import dev.sade.core.ReminderStatus
import dev.sade.core.EventPriority
import dev.sade.core.ReminderKind
import dev.sade.core.ReminderMoment
import dev.sade.core.ReminderProfile
import dev.sade.core.ReminderProfiles
import dev.sade.core.ProfileReminderPolicy
import dev.sade.core.WeeklyRecurrence
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One durable, globally coordinated schedule, so only the current closest instance escalates. */
object ReminderScheduler {
    const val CHANNEL = "sade_reminders_v2"
    const val ALARM_CHANNEL = "sade_alarm_playback"
    private const val FALLBACK_CHANNEL = "sade_alarm_fallback"
    internal const val ACTION_TICK = "dev.sade.app.REMINDER_TICK"
    internal const val ACTION_REMIND = "dev.sade.app.REMIND" // Old installed pending intents.
    internal const val ACTION_ACKNOWLEDGE = "dev.sade.app.ACKNOWLEDGE"
    internal const val EXTRA_KEY = "occurrence_key"
    internal const val ALARM_NOTIFICATION_ID = 8121
    private const val ACK = "acknowledged"
    private const val DELIVERED = "delivered"
    private const val POSTED = "posted"
    private const val LEGACY_IDS = "legacy_ids"
    private const val LAST_NEAREST = "last_nearest"
    val revision = MutableStateFlow(0L)
    private val timeFormat = DateTimeFormatter.ofPattern("d MMMM · HH.mm", Locale.forLanguageTag("tr-TR"))

    private data class State(val acknowledged: MutableSet<String>, val delivered: MutableSet<String>, val posted: MutableSet<String>, var nearest: String)
    private fun prefs(context: Context) = context.getSharedPreferences("sade_reminder_state_v2", Context.MODE_PRIVATE)
    fun isEnabled(context: Context): Boolean = context.getSharedPreferences("sade_settings", Context.MODE_PRIVATE)
        .getBoolean("awareness_enabled", true)

    /** Turning this off also publishes an empty reminder snapshot; daily watch plans are separate. */
    fun setEnabled(context: Context, enabled: Boolean) {
        EventStore(context).withAllEvents {
            check(context.getSharedPreferences("sade_settings", Context.MODE_PRIVATE).edit()
                .putBoolean("awareness_enabled", enabled).commit()) { "Ayar kaydedilemedi." }
        }
        rescheduleAll(context)
        revision.value += 1
        SadeWidgetProvider.updateAll(context)
    }
    private fun read(context: Context): State {
        val p = prefs(context)
        return State(p.getStringSet(ACK, emptySet()).orEmpty().toMutableSet(),
            p.getStringSet(DELIVERED, emptySet()).orEmpty().toMutableSet(),
            p.getStringSet(POSTED, emptySet()).orEmpty().toMutableSet(), p.getString(LAST_NEAREST, "").orEmpty())
    }
    private fun persist(context: Context, state: State) {
        if (!prefs(context).edit().putStringSet(ACK, state.acknowledged).putStringSet(DELIVERED, state.delivered)
                .putStringSet(POSTED, state.posted).putString(LAST_NEAREST, state.nearest).commit()) {
            throw IOException("Hatırlatma durumu kaydedilemedi.")
        }
    }

    fun status(context: Context, nowEpochMillis: Long = System.currentTimeMillis()): ReminderStatus =
        EventStore(context).withAllEvents { events -> ReminderPolicy.status(if (isEnabled(context)) events else emptyList(), read(context).acknowledged,
            nowEpochMillis, ReminderPreferences(context).profiles()) }

    /** Read-only export. Never schedules or publishes while obtaining the source event lock. */
    fun companionSnapshot(context: Context, sourceId: String, revision: Long,
                          nowEpochMillis: Long = System.currentTimeMillis()): CompanionReminderSnapshot =
        EventStore(context).withAllEvents { events ->
            CompanionReminderPolicy.project(if (isEnabled(context)) events else emptyList(), read(context).acknowledged, sourceId, revision,
                nowEpochMillis, profiles = ReminderPreferences(context).profiles())
        }

    /** A stale notification/widget action can never acknowledge a different or edited plan. */
    fun acknowledge(context: Context, occurrenceKey: String): Boolean {
        val accepted = EventStore(context).withAllEvents { events ->
            if (!isEnabled(context)) return@withAllEvents false
            val state = read(context)
            val current = ReminderPolicy.status(events, state.acknowledged, profiles = ReminderPreferences(context).profiles())
            if (current.occurrenceKey != occurrenceKey || current.nearest == null) return@withAllEvents false
            if (!current.acknowledged) {
                state.acknowledged.add(occurrenceKey)
                state.posted.remove(occurrenceKey)
                persist(context, state) // Durable before silencing the alarm or reporting success.
            }
            context.getSystemService(NotificationManager::class.java).cancel(occurrenceKey, 0)
            context.getSystemService(NotificationManager::class.java).cancel(occurrenceKey, 1)
            EventAlarmService.stop(context)
            true
        }
        if (accepted) {
            revision.value += 1
            rescheduleAll(context)
            runCatching { SadeWidgetProvider.updateAll(context) }
        }
        return accepted
    }

    fun acknowledgementIntent(context: Context, occurrenceKey: String): PendingIntent {
        val intent = Intent(context, AcknowledgeReceiver::class.java).apply {
            action = ACTION_ACKNOWLEDGE
            data = Uri.Builder().scheme("sade").authority("acknowledge").appendPath(occurrenceKey).build()
            putExtra(EXTRA_KEY, occurrenceKey)
        }
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun canScheduleExactAlarms(context: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun exactAlarmSettingsIntent(context: Context): Intent = if (Build.VERSION.SDK_INT >= 31)
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
    else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    @Suppress("UNUSED_PARAMETER")
    fun schedule(context: Context, event: CalendarEvent) = rescheduleAll(context)

    fun cancel(context: Context, eventId: String) {
        cancelLegacy(context, eventId)
        context.getSystemService(NotificationManager::class.java).cancel(eventId, 0)
        rescheduleAll(context)
    }

    /** Called after edits, boot, clock changes and permission grants. Never starts FGS from boot. */
    fun rescheduleAll(context: Context) {
        createChannels(context)
        EventStore(context).withAllEvents { events ->
            migrateLegacy(context, events)
            if (!isEnabled(context)) { silenceDisabled(context); return@withAllEvents }
            val now = System.currentTimeMillis()
            val state = read(context)
            val instances = instances(events, now)
            val profiles = ReminderPreferences(context).profiles()
            prune(context, state, instances, profiles)
            val current = ReminderPolicy.status(events, state.acknowledged, now, profiles)
            clearInactiveAlarmFallbacks(context, state, current)
            if (current.alarm == null || EventAlarmService.activeOccurrenceKey?.let { it != current.occurrenceKey } == true)
                EventAlarmService.stop(context)
            scheduleAudibleClock(context, current, profiles, now, retryDelayMillis = 500L)
            persist(context, state)
            // Even a due item added just now must be evaluated promptly. Starting media is
            // deferred to this exact-alarm receiver, including on Android 15 after reboot.
            if (instances.isEmpty()) context.getSystemService(AlarmManager::class.java).cancel(tickIntent(context))
            else setTick(context, now + 500L)
        }
        runCatching { WearSync.publishReminders(context) }
    }

    internal fun tick(context: Context) {
        createChannels(context)
        EventStore(context).withAllEvents { events ->
            if (!isEnabled(context)) { silenceDisabled(context); return@withAllEvents }
            val now = System.currentTimeMillis()
            val state = read(context)
            val instances = instances(events, now)
            val profiles = ReminderPreferences(context).profiles()
            prune(context, state, instances, profiles)
            val current = ReminderPolicy.status(events, state.acknowledged, now, profiles)
            clearInactiveAlarmFallbacks(context, state, current)
            val nearestChanged = state.nearest != current.occurrenceKey.orEmpty()
            instances.forEach { occurrence ->
                val key = ReminderPolicy.occurrenceKey(occurrence)
                if (key in state.acknowledged) return@forEach
                val profile = profileFor(occurrence.event.priority, profiles)
                val moments = ProfileReminderPolicy.notificationMomentsAt(occurrence.startEpochMillis, profile, now)
                val latest = moments.maxByOrNull { it.dueEpochMillis } ?: return@forEach
                moments.filter { legacyDelivered(state, key, profile, it) }.forEach { rememberDelivered(state, key, it) }
                val pending = moments.filter { receipt(key, it) !in state.delivered }
                if (pending.isNotEmpty()) {
                    // Catch up once at the newest relevant deadline; never replay a backlog.
                    val chosen = pending.maxBy { it.dueEpochMillis }
                    if (postReminder(context, occurrence, key, chosen, current.occurrenceKey == key, onlyAlertOnce = false)) {
                        moments.forEach { rememberDelivered(state, key, it) }
                        state.posted.add(key)
                    }
                } else if (key !in state.posted || nearestChanged) {
                    // Refresh only the current acknowledgment action without another sound.
                    if (postReminder(context, occurrence, key, latest, current.occurrenceKey == key, onlyAlertOnce = true)) state.posted.add(key)
                }
            }
            state.nearest = current.occurrenceKey.orEmpty()
            persist(context, state)
            val alarm = current.alarm
            val alarmKey = current.occurrenceKey
            if (alarm != null && alarmKey != null) {
                if (EventAlarmService.activeOccurrenceKey != alarmKey) {
                    try { EventAlarmService.start(context) }
                    catch (_: RuntimeException) { postAlarmFallback(context, alarm, alarmKey) }
                }
            } else EventAlarmService.stop(context)
            planNext(context, instances, current, profiles, state, now)
        }
        revision.value += 1
        runCatching { SadeWidgetProvider.updateAll(context) }
        runCatching { WearSync.publishReminders(context) }
    }

    private fun instances(events: List<CalendarEvent>, now: Long): List<EventOccurrence> = events.filterNot { it.allDay }.flatMap { event ->
        listOfNotNull(WeeklyRecurrence.nextOccurrence(event, now, true), WeeklyRecurrence.nextOccurrence(event, now, false))
            .distinctBy { it.startEpochMillis }
    }

    /** Keep acknowledgment history, but cancel every active surface and both independent clocks. */
    private fun silenceDisabled(context: Context) {
        val state = read(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        state.posted.forEach { manager.cancel(it, 0); manager.cancel(it, 1) }
        manager.cancel(ALARM_NOTIFICATION_ID)
        state.posted.clear(); state.nearest = ""
        persist(context, state)
        context.getSystemService(AlarmManager::class.java).cancel(tickIntent(context))
        cancelAudibleClock(context)
        EventAlarmService.stop(context)
    }

    private fun profileFor(priority: EventPriority, profiles: List<ReminderProfile>) =
        profiles.firstOrNull { it.priority == priority } ?: ReminderProfiles.default(priority)

    private fun receipt(key: String, moment: ReminderMoment) = "$key|${moment.rule.id}|${moment.token}"

    /** Keep only the latest checkpoint per occurrence/rule, even for minute-by-minute repeats. */
    private fun rememberDelivered(state: State, key: String, moment: ReminderMoment) {
        val prefix = "$key|${moment.rule.id}|"
        state.delivered.removeAll { it.startsWith(prefix) }
        state.delivered.add(receipt(key, moment))
    }

    private fun legacyDelivered(state: State, key: String, profile: ReminderProfile, moment: ReminderMoment): Boolean {
        if (moment.rule !in ReminderProfiles.default(profile.priority).rules || moment.rule.repeatMinutes != 0) return false
        val legacy = when (moment.rule.minutesBefore) { 180 -> "THREE_HOURS"; 60 -> "ONE_HOUR"; else -> return false }
        return "$key|$legacy" in state.delivered
    }

    private fun prune(context: Context, state: State, instances: List<EventOccurrence>, profiles: List<ReminderProfile>) {
        val byKey = instances.associateBy(ReminderPolicy::occurrenceKey)
        val valid = byKey.keys
        val ruleIds = profiles.associate { profile -> profile.priority to profile.rules.mapTo(hashSetOf()) { it.id } }
        val manager = context.getSystemService(NotificationManager::class.java)
        (state.posted - valid).forEach { manager.cancel(it, 0); manager.cancel(it, 1) }
        state.acknowledged.retainAll(valid)
        state.delivered.removeAll { marker ->
            val pieces = marker.split('|', limit = 3)
            val occurrence = byKey[pieces[0]] ?: return@removeAll true
            if (pieces.size == 2) pieces[1] !in setOf("THREE_HOURS", "ONE_HOUR")
            else pieces.size != 3 || pieces[1] !in ruleIds[occurrence.event.priority].orEmpty()
        }
        state.posted.retainAll(valid)
        // Removing every notification rule must also remove its previously posted surface.
        instances.forEach { occurrence ->
            val key = ReminderPolicy.occurrenceKey(occurrence)
            if (key in state.acknowledged) {
                manager.cancel(key, 0); manager.cancel(key, 1)
                state.posted.remove(key)
            } else if (profileFor(occurrence.event.priority, profiles).rules.none { it.kind == ReminderKind.NOTIFICATION }) {
                manager.cancel(key, 0)
            }
        }
    }

    private fun planNext(context: Context, instances: List<EventOccurrence>, current: ReminderStatus, profiles: List<ReminderProfile>, state: State, now: Long) {
        scheduleAudibleClock(context, current, profiles, now, retryDelayMillis = 60_000L)
        val future = ArrayList<Long>()
        val nearestAcknowledged = current.occurrenceKey?.let { it in state.acknowledged } == true
        // An acknowledged owner only needs its end/handover boundary, not its old repeat slots.
        if (!nearestAcknowledged)
            current.nextBoundaryEpochMillis?.takeIf { it > now }?.let(future::add)
        instances.forEach { occurrence ->
            val key = ReminderPolicy.occurrenceKey(occurrence)
            if (key !in state.acknowledged) ProfileReminderPolicy.nextNotificationEpoch(occurrence.startEpochMillis,
                profileFor(occurrence.event.priority, profiles), now)?.let(future::add)
            occurrence.endEpochMillis.takeIf { it > now }?.let(future::add)
        }
        // A process/service kill must not permanently silence an unacknowledged alarm.
        if (current.alarm != null && !nearestAcknowledged) future.add(now + 60_000L)
        val next = future.minOrNull()
        if (next == null) context.getSystemService(AlarmManager::class.java).cancel(tickIntent(context))
        else setTick(context, next)
    }

    private fun clearInactiveAlarmFallbacks(context: Context, state: State, current: ReminderStatus) {
        val manager = context.getSystemService(NotificationManager::class.java)
        state.posted.forEach { key -> if (current.alarm == null || key != current.occurrenceKey) manager.cancel(key, 1) }
    }

    private fun setTick(context: Context, at: Long) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val intent = tickIntent(context)
        if (canScheduleExactAlarms(context)) {
            try { manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent); return }
            catch (_: SecurityException) { /* Permission was revoked between check and call. */ }
        }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
    }
    private fun tickIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(context, 0,
        Intent(context, ReminderReceiver::class.java).setAction(ACTION_TICK).setData(Uri.parse("sade://reminder-policy/tick")),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** The audible deadline is independent of other apps/events' allow-while-idle quotas. */
    private fun scheduleAudibleClock(context: Context, current: ReminderStatus, profiles: List<ReminderProfile>, now: Long, retryDelayMillis: Long) {
        val nearest = current.nearest
        val key = current.occurrenceKey
        if (nearest == null || key == null || current.acknowledged || !canScheduleExactAlarms(context)) {
            cancelAudibleClock(context)
            return
        }
        val profile = profileFor(nearest.event.priority, profiles)
        val nextStart = ProfileReminderPolicy.nextAlarmEpoch(nearest.startEpochMillis, nearest.endEpochMillis, profile, now)
        val pendingRetry = if (current.alarm != null && EventAlarmService.activeOccurrenceKey != key) {
            // Do not turn an already-expired short pulse into a retry at a later time.
            val until = ProfileReminderPolicy.alarmWindowAt(nearest.startEpochMillis, nearest.endEpochMillis, profile, now)?.untilEpochMillis
            (now + retryDelayMillis).takeIf { until != null && it < until }
        } else null
        val at = listOfNotNull(nextStart, pendingRetry).minOrNull()
        if (at == null) { cancelAudibleClock(context); return }
        val show = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.Builder().scheme("sade").authority("alarm").appendPath("show").appendPath(key).build()
            putExtra("event_id", nearest.event.id)
            putExtra("event_start", nearest.startEpochMillis)
            putExtra("show_reminder", true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val showPending = PendingIntent.getActivity(context, 8122, show,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            context.getSystemService(AlarmManager::class.java).setAlarmClock(AlarmManager.AlarmClockInfo(at, showPending), audibleIntent(context))
        } catch (_: SecurityException) { cancelAudibleClock(context) }
    }

    internal fun cancelAudibleClock(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(audibleIntent(context))
    }

    /** Called after the audio service takes ownership, so it cannot cancel the next burst. */
    internal fun refreshAudibleClock(context: Context) {
        EventStore(context).withAllEvents { events ->
            if (!isEnabled(context)) { cancelAudibleClock(context); return@withAllEvents }
            val profiles = ReminderPreferences(context).profiles()
            val now = System.currentTimeMillis()
            val current = ReminderPolicy.status(events, read(context).acknowledged, now, profiles)
            scheduleAudibleClock(context, current, profiles, now, retryDelayMillis = 60_000L)
        }
    }

    private fun audibleIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(context, 0,
        Intent(context, ReminderReceiver::class.java).setAction(ACTION_TICK).setData(Uri.parse("sade://reminder-policy/audible")),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun migrateLegacy(context: Context, events: List<CalendarEvent>) {
        val previous = prefs(context).getStringSet(LEGACY_IDS, emptySet()).orEmpty()
        (previous + events.map { it.id }).forEach { cancelLegacy(context, it) }
        prefs(context).edit().putStringSet(LEGACY_IDS, events.mapTo(hashSetOf()) { it.id }).apply()
    }
    private fun cancelLegacy(context: Context, id: String) {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMIND)
            .setData(Uri.Builder().scheme("sade").authority("reminder").appendPath(id).build())
        PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let {
            context.getSystemService(AlarmManager::class.java).cancel(it); it.cancel()
        }
        context.getSystemService(NotificationManager::class.java).cancel(id, 0)
    }

    internal fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Etkinlik hatırlatmaları", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Öncelik profiline göre ayarladığın zamanlarda hatırlatır."
            enableVibration(true)
        })
        manager.createNotificationChannel(NotificationChannel(ALARM_CHANNEL, "Onay bekleyen etkinlik alarmı", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "En yakın etkinliğin öncelik profiline göre çalışan farkındalık alarmı."
            setSound(null, null)
            enableVibration(true)
        })
        manager.createNotificationChannel(NotificationChannel(FALLBACK_CHANNEL, "Alarm bağlantı uyarısı", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Sesli alarm hizmeti başlatılamadığında gösterilen uyarı."
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            enableVibration(true)
        })
    }

    private fun notificationsAllowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }
    private fun postReminder(context: Context, occurrence: EventOccurrence, key: String, moment: ReminderMoment, nearest: Boolean, onlyAlertOnce: Boolean): Boolean {
        if (!notificationsAllowed(context)) return false
        val minutes = ((occurrence.startEpochMillis - moment.dueEpochMillis).coerceAtLeast(0L) / 60_000L).toInt()
        val label = if (minutes == 0) "Etkinlik zamanı" else if (minutes % 60 == 0) "${minutes / 60} saat öncesi hatırlatması" else "$minutes dakika öncesi hatırlatması"
        val builder = baseNotification(context, CHANNEL, occurrence, showAwareness = nearest)
            .setContentText("$label · ${timeFormat.format(Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(ZoneId.systemDefault()))}")
            .setOnlyAlertOnce(onlyAlertOnce).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER)
        if (nearest) builder.addAction(Notification.Action.Builder(null, "Farkındayım", acknowledgementIntent(context, key)).build())
        return try { context.getSystemService(NotificationManager::class.java).notify(key, 0, builder.build()); true }
        catch (_: SecurityException) { false }
    }
    internal fun alarmNotification(context: Context, occurrence: EventOccurrence, key: String): Notification =
        baseNotification(context, ALARM_CHANNEL, occurrence).setContentText("Etkinliğin yaklaşıyor. Farkındayım diyerek alarmı kapat.")
            .setCategory(Notification.CATEGORY_ALARM).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Farkındayım", acknowledgementIntent(context, key)).build()).build()

    internal fun postAlarmFallback(context: Context, occurrence: EventOccurrence, key: String) {
        if (!isEnabled(context)) return
        EventStore(context).withAllEvents { events ->
            runCatching {
                val state = read(context)
                val current = ReminderPolicy.status(events, state.acknowledged, profiles = ReminderPreferences(context).profiles())
                if (current.alarm == null || current.occurrenceKey != key) return@runCatching
                val notification = baseNotification(context, FALLBACK_CHANNEL, occurrence)
                    .setContentText("Alarm başlatılamadı. Uygulamayı açıp alarm izinlerini kontrol et.")
                    .setCategory(Notification.CATEGORY_ALARM)
                    .addAction(Notification.Action.Builder(null, "Farkındayım", acknowledgementIntent(context, key)).build()).build()
                context.getSystemService(NotificationManager::class.java).notify(key, 1, notification)
                // Track fallback notices too, so edits/deletion/expiry remove them reliably.
                state.posted.add(key)
                persist(context, state)
            }
        }
    }
    private fun baseNotification(context: Context, channel: String, occurrence: EventOccurrence, showAwareness: Boolean = false): Notification.Builder {
        val open = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.Builder().scheme("sade").authority("event").appendPath(occurrence.event.id).appendPath(occurrence.startEpochMillis.toString()).build()
            putExtra("event_id", occurrence.event.id); putExtra("event_start", occurrence.startEpochMillis)
            putExtra("show_reminder", channel != CHANNEL || showAwareness)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return Notification.Builder(context, channel).setSmallIcon(R.drawable.widget_reminder_icon)
            .setColor(when (occurrence.event.priority) {
                EventPriority.RED -> 0xFFBE493E.toInt(); EventPriority.ORANGE -> 0xFFDA8737.toInt()
                EventPriority.YELLOW -> 0xFFC4A22B.toInt(); EventPriority.DEFAULT -> 0xFF657350.toInt()
            })
            .setContentTitle(occurrence.event.title).setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setShowWhen(true).setWhen(occurrence.startEpochMillis)
    }
}
