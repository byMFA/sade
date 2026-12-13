package dev.sade.wear.reminders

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
import androidx.core.content.ContextCompat
import androidx.wear.phone.interactions.notifications.BridgingConfig
import androidx.wear.phone.interactions.notifications.BridgingManager
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import dev.sade.core.CompanionReminderOccurrence
import dev.sade.core.CompanionReminderPolicy
import dev.sade.core.CompanionReminderSnapshot
import dev.sade.core.ReminderPolicy
import dev.sade.core.EventPriority
import dev.sade.core.ReminderKind
import dev.sade.core.ReminderRule
import dev.sade.core.ReminderProfile
import dev.sade.core.ReminderProfiles
import dev.sade.core.ReminderMoment
import dev.sade.core.ProfileReminderPolicy
import dev.sade.wear.R
import dev.sade.wear.SadeTileService
import dev.sade.wear.WatchActivity
import dev.sade.wear.WatchDataService
import dev.sade.wear.WatchPriorityColors
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

/** The key is authored by the phone before event IDs/notes are trimmed for the watch. */
data class WatchReminderStatus(
    val nearest: CompanionReminderOccurrence?, val occurrenceKey: String?, val acknowledged: Boolean,
    val urgent: CompanionReminderOccurrence?, val alarm: CompanionReminderOccurrence?, val nextBoundaryEpochMillis: Long?,
    val pendingAcknowledgement: Boolean = false,
)

object WatchReminders {
    internal const val TICK = "dev.sade.wear.REMINDER_TICK"
    internal const val ACKNOWLEDGE = "dev.sade.wear.ACKNOWLEDGE"
    internal const val EXTRA_KEY = "occurrence_key"
    internal const val EXTRA_SOURCE = "source_id"
    internal const val ALARM_ID = 8141
    private const val CHANNEL = "sade_watch_reminders_v1"
    private const val ALARM_CHANNEL = "sade_watch_alarm_v2"
    private const val FALLBACK_CHANNEL = "sade_watch_alarm_fallback_v1"
    private const val COLOR_PROFILE_BYTES = 200_000
    private const val SNAPSHOT_LIMIT = 110_000 + COLOR_PROFILE_BYTES
    private val lock = Any()
    private val colorProfileWorker = Executors.newSingleThreadExecutor()
    private val format = DateTimeFormatter.ofPattern("d MMMM · HH.mm", Locale.forLanguageTag("tr-TR"))
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("sade_watch_reminders_v1", Context.MODE_PRIVATE)

    private fun snapshot(context: Context): CompanionReminderSnapshot? =
        prefs(context).getString("snapshot", null)?.let { runCatching { decode(it) }.getOrNull() }

    private fun decode(raw: String): CompanionReminderSnapshot {
        require(raw.length <= SNAPSHOT_LIMIT)
        val data = JSONObject(raw)
        val version = data.getInt("version")
        require(version in 1..2)
        val source = data.getString("sourceId")
        require(source.isNotBlank() && source.length <= 100 && data.getLong("revision") >= 0)
        val array = data.getJSONArray("occurrences")
        require(array.length() <= 100)
        val items = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            CompanionReminderOccurrence(item.getString("key"), item.getString("title"),
                item.getLong("startEpochMillis"), item.getInt("durationMinutes"),
                EventPriority.fromName(item.optString("priority")), item.optionalColor()).also {
                require(CompanionReminderPolicy.valid(it))
            }
        }
        require(items.map { it.key }.distinct().size == items.size)
        val valid = items.mapTo(hashSetOf()) { it.key }
        val ack = data.optJSONArray("acknowledgedKeys") ?: JSONArray()
        require(ack.length() <= 100)
        val profileArray = data.optJSONArray("profiles") ?: JSONArray()
        require(profileArray.length() <= EventPriority.entries.size)
        val colorProfiles = data.optJSONArray("colorProfiles") ?: JSONArray()
        require(colorProfiles.length() <= ReminderProfiles.MAX_COLORS)
        val profiles = buildList {
            for (index in 0 until profileArray.length()) add(decodeProfile(profileArray.getJSONObject(index), null))
            for (index in 0 until colorProfiles.length()) {
                val profile = colorProfiles.getJSONObject(index)
                add(decodeProfile(profile, requireNotNull(profile.optionalColor())))
            }
        }
        return CompanionReminderSnapshot(source, data.getLong("revision"), data.getLong("updatedAt"), items,
            (0 until ack.length()).map { ack.getString(it) }.filterTo(hashSetOf()) { it in valid }, ReminderProfiles.normalized(profiles))
    }

    private fun decodeProfile(data: JSONObject, color: Int?): ReminderProfile {
        val rules = data.optJSONArray("rules") ?: JSONArray()
        require(rules.length() <= ReminderProfiles.MAX_RULES)
        return ReminderProfile(EventPriority.fromName(data.optString("priority")), (0 until rules.length()).map { index ->
            val rule = rules.getJSONObject(index)
            ReminderRule(rule.getString("id"), ReminderKind.valueOf(rule.getString("kind")), rule.getInt("minutesBefore"),
                rule.optInt("repeatMinutes", 0))
        }, data.optInt("urgentBeforeMinutes", 60), color)
    }

    private fun JSONObject.optionalColor(): Int? = optLong("colorArgb", 0)
        .takeIf { it in 0xFF000000.toInt().toLong()..-1L }?.toInt()

    private fun readColors(input: InputStream): JSONArray = input.use { stream ->
        val bytes = ByteArray(COLOR_PROFILE_BYTES + 1)
        var size = 0
        while (size < bytes.size) {
            val count = stream.read(bytes, size, bytes.size - size)
            if (count <= 0) break
            size += count
        }
        require(size <= COLOR_PROFILE_BYTES)
        JSONArray(String(bytes, 0, size, Charsets.UTF_8))
    }

    private fun pending(context: Context) = runCatching { JSONObject(prefs(context).getString("pending", "{}") ?: "{}") }.getOrDefault(JSONObject())
    private fun optimistic(context: Context, current: CompanionReminderSnapshot): Set<String> {
        val requests = pending(context)
        return prefs(context).getStringSet("confirmed", emptySet()).orEmpty() + requests.keys().asSequence().map { requests.getJSONObject(it) }
            .filter { it.optString("sourceId") == current.sourceId }.map { it.optString("occurrenceKey") }.toSet()
    }

    fun status(context: Context, nowEpochMillis: Long = System.currentTimeMillis()): WatchReminderStatus = synchronized(lock) {
        val current = snapshot(context) ?: return@synchronized WatchReminderStatus(null, null, false, null, null, null)
        val state = CompanionReminderPolicy.status(current, optimistic(context, current), nowEpochMillis)
        val waiting = pending(context).let { requests -> requests.keys().asSequence().any {
            requests.getJSONObject(it).optString("occurrenceKey") == state.nearest?.key
        } }
        WatchReminderStatus(state.nearest, state.nearest?.key, state.acknowledged, state.urgent, state.alarm,
            state.nextBoundaryEpochMillis, waiting)
    }

    fun canAcknowledge(context: Context, nowEpochMillis: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        val current = snapshot(context) ?: return@synchronized false
        val state = status(context, nowEpochMillis)
        val item = state.nearest ?: return@synchronized false
        val profile = ReminderProfiles.profile(item.priority, current.profiles, item.colorArgb)
        val lead = maxOf(profile.urgentBeforeMinutes, profile.rules.maxOfOrNull { it.minutesBefore } ?: 0)
        !state.acknowledged && nowEpochMillis >= item.startEpochMillis - lead.toLong() * 60_000L
    }

    /** A local tap silences this watch immediately, then awaits authoritative phone validation. */
    fun acknowledge(context: Context, key: String, expectedSource: String? = null): Boolean {
        synchronized(lock) {
            val current = snapshot(context) ?: return false
            if (expectedSource != null && current.sourceId != expectedSource) return false
            val state = status(context)
            if (state.occurrenceKey != key || state.nearest == null) return false
            if (state.acknowledged) return true
            val requests = pending(context)
            val id = UUID.randomUUID().toString()
            requests.put(id, JSONObject().put("occurrenceKey", key).put("createdAt", System.currentTimeMillis())
                .put("sourceId", current.sourceId).put("snapshotRevision", current.revision))
            if (!prefs(context).edit().putString("pending", requests.toString())
                    .putStringSet("posted", prefs(context).getStringSet("posted", emptySet()).orEmpty() - key).commit()) return false
            cancelNotifications(context, key)
        }
        WatchAlarmService.stop(context)
        retryAcknowledgements(context)
        reschedule(context)
        return true
    }

    fun retryAcknowledgements(context: Context) {
        val requests = synchronized(lock) { pending(context) }
        requests.keys().forEach { id ->
            val request = requests.getJSONObject(id)
            val data = PutDataMapRequest.create("/sade/awareness/$id").apply {
                dataMap.putString("occurrenceKey", request.getString("occurrenceKey"))
                dataMap.putString("sourceId", request.getString("sourceId"))
                dataMap.putLong("createdAt", request.getLong("createdAt"))
                dataMap.putLong("snapshotRevision", request.getLong("snapshotRevision"))
                dataMap.putLong("attemptAt", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            runCatching { Wearable.getDataClient(context).putDataItem(data) }
        }
    }

    fun consume(context: Context, item: DataItem): Boolean {
        val path = item.uri.path ?: return false
        if (path != "/sade/reminders" && !path.startsWith("/sade/awareness-result/")) return false
        val data = runCatching { DataMapItem.fromDataItem(item).dataMap }.getOrNull() ?: return false
        if (path == "/sade/reminders") {
            val raw = data.getString("snapshot") ?: return false
            val profileAsset = data.getAsset("colorProfilesAsset")
            if (profileAsset == null) return consumeSnapshot(context, raw)
            val app = context.applicationContext
            // Loading an overflow asset must not block the tile or activity listener.
            val load = runCatching { Wearable.getDataClient(app).getFdForAsset(profileAsset) }
                .getOrElse { return consumeSnapshot(context, raw) }
            load.addOnCompleteListener(colorProfileWorker) { result ->
                val expanded = runCatching {
                    val profiles = readColors(result.result.inputStream)
                    JSONObject(raw).put("colorProfiles", profiles).toString()
                }.getOrDefault(raw)
                consumeSnapshot(app, expanded)
            }
            return false
        } else {
            val id = path.removePrefix("/sade/awareness-result/")
            if (!id.matches(Regex("[a-zA-Z0-9-]{1,80}"))) return false
            val result = runCatching { JSONObject(data.getString("result") ?: return false) }.getOrNull() ?: return false
            synchronized(lock) {
                val current = snapshot(context) ?: return false
                val requests = pending(context)
                val request = requests.optJSONObject(id) ?: return false
                if (result.optString("sourceId") != request.optString("sourceId") || current.sourceId != request.optString("sourceId") ||
                    result.optString("occurrenceKey") != request.optString("occurrenceKey")) return false
                val confirmed = prefs(context).getStringSet("confirmed", emptySet()).orEmpty().toMutableSet()
                val key = request.getString("occurrenceKey")
                if (result.optBoolean("ok")) confirmed.add(key) else confirmed.remove(key)
                requests.remove(id)
                check(prefs(context).edit().putString("pending", requests.toString()).putStringSet("confirmed", confirmed)
                    .putString("message", result.optString("message")).commit())
            }
            runCatching {
                Wearable.getNodeClient(context).localNode.addOnSuccessListener { node ->
                    val requestUri = Uri.Builder().scheme("wear").authority(node.id).path("/sade/awareness/$id").build()
                    Wearable.getDataClient(context).deleteDataItems(requestUri)
                }
            }
        }
        reschedule(context)
        return true
    }

    private fun consumeSnapshot(context: Context, raw: String): Boolean {
        val incoming = runCatching { decode(raw) }.getOrNull() ?: return false
        synchronized(lock) {
            val p = prefs(context)
            val previous = snapshot(context)
            val retired = p.getStringSet("retired_sources", emptySet()).orEmpty().toMutableSet()
            if (incoming.sourceId in retired || previous?.sourceId == incoming.sourceId && incoming.revision <= previous.revision) return false
            val newSource = previous != null && previous.sourceId != incoming.sourceId
            if (newSource && incoming.updatedAt < previous!!.updatedAt) return false
            val requests = if (newSource) JSONObject() else pending(context)
            val valid = incoming.occurrences.mapTo(hashSetOf()) { it.key }
            requests.keys().asSequence().toList().forEach { id -> if (requests.getJSONObject(id).optString("occurrenceKey") !in valid) requests.remove(id) }
            val confirmed = if (newSource) emptySet() else p.getStringSet("confirmed", emptySet()).orEmpty().intersect(valid)
            val delivered = if (newSource) emptySet() else p.getStringSet("delivered", emptySet()).orEmpty().filterTo(hashSetOf()) { it.substringBefore('|') in valid }
            val posted = p.getStringSet("posted", emptySet()).orEmpty()
            (posted - valid + incoming.acknowledgedKeys).forEach { cancelNotifications(context, it) }
            if (newSource) { previous?.let { retired.add(it.sourceId) }; posted.forEach { cancelNotifications(context, it) } }
            check(p.edit().putString("snapshot", raw).putString("pending", requests.toString())
                .putStringSet("confirmed", confirmed).putStringSet("delivered", delivered)
                .putStringSet("posted", if (newSource) emptySet() else posted.intersect(valid) - incoming.acknowledgedKeys)
                .putStringSet("retired_sources", retired.toList().takeLast(8).toSet()).commit())
        }
        retryAcknowledgements(context)
        reschedule(context)
        return true
    }

    fun canScheduleExactAlarms(context: Context) = Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    fun exactAlarmSettingsIntent(context: Context) = if (Build.VERSION.SDK_INT >= 31)
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    fun reschedule(context: Context) = evaluate(context, deliver = false, allowAlarm = false)
    internal fun tick(context: Context) = evaluate(context, deliver = true, allowAlarm = true)

    private fun evaluate(context: Context, deliver: Boolean, allowAlarm: Boolean) {
        createChannels(context)
        synchronized(lock) {
            val current = snapshot(context)
            val now = System.currentTimeMillis()
            val items = current?.occurrences.orEmpty().filter { it.endEpochMillis > now }
            val state = status(context, now)
            val p = prefs(context)
            val nearestChanged = p.getString("nearest", "") != state.occurrenceKey.orEmpty()
            val delivered = p.getStringSet("delivered", emptySet()).orEmpty().toMutableSet()
            val posted = p.getStringSet("posted", emptySet()).orEmpty().toMutableSet()
            val valid = items.mapTo(hashSetOf()) { it.key }
            (posted - valid).forEach { cancelNotifications(context, it) }
            posted.retainAll(valid)
            val rulePrefixes = items.associate { item -> item.key to ReminderProfiles.profile(item.priority, current?.profiles.orEmpty(), item.colorArgb).rules
                .filter { it.kind == ReminderKind.NOTIFICATION }.mapTo(hashSetOf()) { "${it.id}:${it.kind.name}:${it.minutesBefore}:${it.repeatMinutes}" } }
            delivered.removeAll { marker -> marker.substringAfter('|').substringBeforeLast(':') !in rulePrefixes[marker.substringBefore('|')].orEmpty() }
            val acknowledgedKeys = current?.let { it.acknowledgedKeys + optimistic(context, it) }.orEmpty()
            if (deliver) items.forEach { item ->
                val profile = ReminderProfiles.profile(item.priority, current?.profiles.orEmpty(), item.colorArgb)
                if (item.key in acknowledgedKeys) { cancelNotifications(context, item.key); posted.remove(item.key); return@forEach }
                val moments = ProfileReminderPolicy.notificationMomentsAt(item.startEpochMillis, profile, now)
                val newMoments = moments.filter { "${item.key}|${it.token}" !in delivered }
                val canAck = item.key == state.occurrenceKey && !state.acknowledged
                val latest = (newMoments.ifEmpty { moments }).maxByOrNull { it.dueEpochMillis }
                if (newMoments.isNotEmpty() && latest != null) {
                    if (postReminder(context, item, latest, canAck, false)) {
                        moments.forEach { moment ->
                            delivered.removeAll { it.startsWith("${item.key}|${moment.rule.id}:") }
                            delivered.add("${item.key}|${moment.token}")
                        }
                        posted.add(item.key)
                    }
                } else if (latest != null && (nearestChanged || item.key !in posted)) {
                    if (postReminder(context, item, latest, canAck, true)) posted.add(item.key)
                } else if (moments.isEmpty() && item.key in posted) {
                    cancelNotifications(context, item.key); posted.remove(item.key)
                }
            }
            val edit = p.edit().putStringSet("delivered", delivered).putStringSet("posted", posted)
            if (deliver) edit.putString("nearest", state.occurrenceKey.orEmpty())
            check(edit.commit())
            if (state.alarm == null) context.getSystemService(NotificationManager::class.java).cancel(ALARM_ID)
            if (state.alarm == null || WatchAlarmService.activeKey?.let { it != state.occurrenceKey } == true) WatchAlarmService.stop(context)
            val alarm = context.getSystemService(AlarmManager::class.java)
            alarm.cancel(tickIntent(context)); alarm.cancel(audibleIntent(context))
            if (items.isNotEmpty()) {
                val nextNotifications = items.filter { it.key !in acknowledgedKeys }.mapNotNull { item ->
                    ProfileReminderPolicy.nextNotificationEpoch(item.startEpochMillis,
                        ReminderProfiles.profile(item.priority, current?.profiles.orEmpty(), item.colorArgb), now)
                }
                val next = (nextNotifications + listOfNotNull(state.nextBoundaryEpochMillis)).filter { it > now }.minOrNull()
                val first = if (!deliver) now + 500L else next
                first?.let { setTick(context, it) }
                if (state.alarm != null && WatchAlarmService.activeKey != state.occurrenceKey && allowAlarm) {
                    runCatching { WatchAlarmService.start(context) }
                        .onFailure { postAlarmFallback(context, state.alarm, state.occurrenceKey.orEmpty()) }
                }
                refreshAudibleClockLocked(context, current, state, now)
            }
            updateBridging(context, current != null)
        }
        invalidateUi(context)
    }

    private fun setTick(context: Context, at: Long) {
        val manager = context.getSystemService(AlarmManager::class.java)
        if (canScheduleExactAlarms(context)) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, tickIntent(context))
        else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, tickIntent(context))
    }
    private fun setAudible(context: Context, at: Long) {
        val manager = context.getSystemService(AlarmManager::class.java)
        if (canScheduleExactAlarms(context)) manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, open(context)), audibleIntent(context))
        else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, audibleIntent(context))
    }
    internal fun refreshAudibleClock(context: Context) = synchronized(lock) {
        refreshAudibleClockLocked(context, snapshot(context), status(context), System.currentTimeMillis())
    }
    private fun refreshAudibleClockLocked(context: Context, current: CompanionReminderSnapshot?, state: WatchReminderStatus, now: Long) {
        cancelAudibleClock(context)
        val item = state.nearest ?: return
        if (state.acknowledged) return
        if (state.alarm != null && WatchAlarmService.activeKey != state.occurrenceKey) {
            setAudible(context, now + 600L)
            return
        }
        val profile = ReminderProfiles.profile(item.priority, current?.profiles.orEmpty(), item.colorArgb)
        ProfileReminderPolicy.nextAlarmEpoch(item.startEpochMillis, item.endEpochMillis, profile, now)?.let { setAudible(context, it) }
    }
    internal fun cancelAudibleClock(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(audibleIntent(context))
    }

    /** Both the event content and phone source must still identify the live unacknowledged alarm. */
    internal fun currentAlarm(context: Context, source: String?, key: String?): CompanionReminderOccurrence? = synchronized(lock) {
        val current = snapshot(context) ?: return@synchronized null
        if (source == null || key == null || current.sourceId != source) return@synchronized null
        CompanionReminderPolicy.status(current, optimistic(context, current), System.currentTimeMillis()).alarm?.takeIf { it.key == key }
    }

    private fun alarmScreenIntent(context: Context, source: String, key: String): PendingIntent {
        val intent = Intent(context, WatchAlarmActivity::class.java)
            .setData(Uri.Builder().scheme("sade").authority("watch-alarm").appendPath(source).appendPath(key).build())
            .putExtra(EXTRA_KEY, key).putExtra(EXTRA_SOURCE, source)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        // Wear OS does not support notification full-screen intents. This is opened only by
        // a user tapping the alarm notification, never by a background Activity launch.
        return PendingIntent.getActivity(context, 8242, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    private fun tickIntent(context: Context) = PendingIntent.getBroadcast(context, 8240,
        Intent(context, WatchReminderReceiver::class.java).setAction(TICK).setData(Uri.parse("sade://watch-reminders/tick")), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun audibleIntent(context: Context) = PendingIntent.getBroadcast(context, 8241,
        Intent(context, WatchReminderReceiver::class.java).setAction(TICK).setData(Uri.parse("sade://watch-reminders/audible")), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun acknowledgementIntent(context: Context, key: String): PendingIntent = PendingIntent.getBroadcast(context, 0,
        Intent(context, WatchAcknowledgeReceiver::class.java).setAction(ACKNOWLEDGE)
            .setData(Uri.Builder().scheme("sade").authority("watch-acknowledge").appendPath(key).build()).putExtra(EXTRA_KEY, key),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun open(context: Context): PendingIntent = PendingIntent.getActivity(context, 0,
        Intent(context, WatchActivity::class.java).putExtra("show_reminder", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    internal fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Yaklaşan planlar", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) })
        manager.createNotificationChannel(NotificationChannel(ALARM_CHANNEL, "Plan alarmı", NotificationManager.IMPORTANCE_HIGH).apply {
            // The foreground service owns looping alarm audio/haptics; this channel only draws attention.
            setSound(null, null); enableVibration(false)
        })
        manager.createNotificationChannel(NotificationChannel(FALLBACK_CHANNEL, "Plan alarmı uyarısı", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true)
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        })
    }
    private fun postReminder(context: Context, item: CompanionReminderOccurrence, moment: ReminderMoment, canAck: Boolean, silent: Boolean): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val notification = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_sade).setContentTitle(item.title)
            .setContentText("${item.startEpochMillis.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(format) }} · ${remainingLabel(item)}")
            .setContentIntent(open(context)).setColor(item.colorArgb ?: WatchPriorityColors.accent(item.priority)).setCategory(Notification.CATEGORY_REMINDER).setOnlyAlertOnce(silent)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setLocalOnly(true)
        if (canAck) notification.addAction(Notification.Action.Builder(null, "Farkındayım", acknowledgementIntent(context, item.key)).build())
        return runCatching { context.getSystemService(NotificationManager::class.java).notify(item.key, 0, notification.build()); true }.getOrDefault(false)
    }
    internal fun alarmNotification(context: Context, item: CompanionReminderOccurrence, key: String) = Notification.Builder(context, ALARM_CHANNEL)
        .setSmallIcon(R.drawable.ic_sade).setContentTitle(item.title).setContentText("${remainingLabel(item)} · Farkındayım ile sustur")
        .setContentIntent(snapshot(context)?.let { alarmScreenIntent(context, it.sourceId, key) } ?: open(context))
        .setColor(WatchPriorityColors.accent(item.priority)).setCategory(Notification.CATEGORY_ALARM).setOngoing(true).setOnlyAlertOnce(true)
        .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
        .setVisibility(Notification.VISIBILITY_PRIVATE).setLocalOnly(true)
        .addAction(Notification.Action.Builder(null, "Alarmı aç",
            snapshot(context)?.let { alarmScreenIntent(context, it.sourceId, key) } ?: open(context)).build())
        .addAction(Notification.Action.Builder(null, "Farkındayım", acknowledgementIntent(context, key)).build()).build()
    private fun postAlarmFallback(context: Context, item: CompanionReminderOccurrence, key: String) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val fallback = Notification.Builder(context, FALLBACK_CHANNEL).setSmallIcon(R.drawable.ic_sade)
            .setContentTitle(item.title).setContentText("${remainingLabel(item)} · Farkındayım ile onayla")
            .setColor(WatchPriorityColors.accent(item.priority)).setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(snapshot(context)?.let { alarmScreenIntent(context, it.sourceId, key) } ?: open(context)).setOnlyAlertOnce(true)
            .setLocalOnly(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, "Alarmı aç",
                snapshot(context)?.let { alarmScreenIntent(context, it.sourceId, key) } ?: open(context)).build())
            .addAction(Notification.Action.Builder(null, "Farkındayım", acknowledgementIntent(context, key)).build()).build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(ALARM_ID, fallback) }
    }
    private fun remainingLabel(item: CompanionReminderOccurrence): String {
        val remaining = ((item.startEpochMillis - System.currentTimeMillis() + 59_999L) / 60_000L).coerceAtLeast(0)
        return when {
            item.startEpochMillis <= System.currentTimeMillis() -> "Etkinlik başladı"
            remaining % 60L == 0L && remaining >= 60 -> "${remaining / 60} saat kaldı"
            else -> "$remaining dakika kaldı"
        }
    }
    private fun cancelNotifications(context: Context, key: String) { context.getSystemService(NotificationManager::class.java).cancel(key, 0) }
    private fun updateBridging(context: Context, hasSnapshot: Boolean) {
        val notifications = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val ready = hasSnapshot && notifications && canScheduleExactAlarms(context)
        // On an old/unconfigured watch retain phone mirroring; never suppress it before local reminders work.
        if (lastBridgingReady != ready) {
            runCatching { BridgingManager.fromContext(context).setConfig(BridgingConfig.Builder(context, !ready).build()) }
                .onSuccess { lastBridgingReady = ready }
        }
    }
    private var lastBridgingReady: Boolean? = null
    private fun invalidateUi(context: Context) {
        SadeTileService.requestUpdate(context)
        context.sendBroadcast(Intent(WatchDataService.ACTION_REFRESH).setPackage(context.packageName))
    }
}
