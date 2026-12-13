package dev.sade.app.wear

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import dev.sade.app.data.EventStore
import dev.sade.core.CalendarEvent
import dev.sade.core.CompanionReminderSnapshot
import dev.sade.app.reminders.ReminderScheduler
import dev.sade.app.reminders.ReminderProfileJson
import com.google.android.gms.tasks.Tasks
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import dev.sade.core.TodayAgendaSpeech
import dev.sade.core.WeeklyRecurrence
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId

/** Bounded DataItems carry both the upcoming cache and today's complete chronological agenda. */
object WearSync {
    private const val REMINDER_WIRE_BUDGET = 80_000
    private val reminderWorker = Executors.newSingleThreadExecutor()
    private val reminderPending = AtomicBoolean(false)
    private val identityLock = Any()
    private fun reminderPrefs(context: Context) = context.applicationContext.getSharedPreferences("sade_wear_reminder_wire", Context.MODE_PRIVATE)

    fun reminderSourceId(context: Context): String = synchronized(identityLock) {
        val prefs = reminderPrefs(context)
        prefs.getString("source_id", null) ?: UUID.randomUUID().toString().also {
            check(prefs.edit().putString("source_id", it).commit())
        }
    }
    fun reminderRevision(context: Context): Long = synchronized(identityLock) { reminderPrefs(context).getLong("revision", 0L) }

    /** Enqueue only: callers may still hold EventStore's reentrant event lock. */
    fun publishReminders(context: Context) {
        val app = context.applicationContext
        if (!reminderPending.compareAndSet(false, true)) return
        reminderWorker.execute {
            reminderPending.set(false)
            runCatching {
                val source = reminderSourceId(app)
                val revision = synchronized(identityLock) {
                    val prefs = reminderPrefs(app)
                    val next = prefs.getLong("revision", 0L) + 1L
                    check(prefs.edit().putLong("revision", next).commit())
                    next
                }
                var snapshot = ReminderScheduler.companionSnapshot(app, source, revision)
                var encoded = encodeReminderSnapshot(snapshot)
                // Old watches still read the same four profiles. Keep the optional color array
                // outside the DataItem payload when all the configured rules would make it too large.
                val colorProfilesAsset = if (encoded.toByteArray(Charsets.UTF_8).size > REMINDER_WIRE_BUDGET &&
                    snapshot.profiles.any { it.colorArgb != null }) {
                    val colorProfiles = JSONArray().apply {
                        snapshot.profiles.filter { it.colorArgb != null }.forEach { put(ReminderProfileJson.encode(it)) }
                    }
                    snapshot = snapshot.copy(profiles = snapshot.profiles.filter { it.colorArgb == null })
                    encoded = encodeReminderSnapshot(snapshot)
                    Asset.createFromBytes(colorProfiles.toString().toByteArray(Charsets.UTF_8))
                } else null
                // The DataItem budget includes UTF-8 expansion and acknowledged tokens.
                while (encoded.toByteArray(Charsets.UTF_8).size > REMINDER_WIRE_BUDGET && snapshot.occurrences.isNotEmpty()) {
                    val kept = snapshot.occurrences.dropLast(1)
                    snapshot = snapshot.copy(occurrences = kept,
                        acknowledgedKeys = snapshot.acknowledgedKeys.intersect(kept.mapTo(hashSetOf()) { it.key }))
                    encoded = encodeReminderSnapshot(snapshot)
                }
                val request = PutDataMapRequest.create("/sade/reminders").apply {
                    dataMap.putString("snapshot", encoded)
                    if (colorProfilesAsset != null) dataMap.putAsset("colorProfilesAsset", colorProfilesAsset)
                }.asPutDataRequest().setUrgent()
                // One ordered writer prevents an older asynchronous update becoming the last DataItem.
                Tasks.await(Wearable.getDataClient(app).putDataItem(request), 10, TimeUnit.SECONDS)
            }.onFailure { Log.w("SadeWear", "Reminder sync unavailable", it) }
        }
    }

    private fun encodeReminderSnapshot(snapshot: CompanionReminderSnapshot): String = JSONObject().apply {
        put("version", 2); put("sourceId", snapshot.sourceId); put("revision", snapshot.revision)
        put("updatedAt", snapshot.updatedAt)
        put("profiles", JSONArray().apply {
            snapshot.profiles.filter { it.colorArgb == null }.forEach { put(ReminderProfileJson.encode(it)) }
        })
        val colorProfiles = snapshot.profiles.filter { it.colorArgb != null }
        if (colorProfiles.isNotEmpty()) put("colorProfiles", JSONArray().apply {
            colorProfiles.forEach { put(ReminderProfileJson.encode(it)) }
        })
        put("occurrences", JSONArray().apply { snapshot.occurrences.forEach { item ->
            put(JSONObject().put("key", item.key).put("title", item.title)
                .put("startEpochMillis", item.startEpochMillis).put("durationMinutes", item.durationMinutes)
                .put("priority", item.priority.name).apply { item.colorArgb?.let { put("colorArgb", it) } })
        } })
        put("acknowledgedKeys", JSONArray(snapshot.acknowledgedKeys.sorted()))
    }.toString()

    fun publish(context: Context, events: List<CalendarEvent>) {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val daily = TodayAgendaSpeech.occurrences(events, today, zone)
        val dailyRows = daily.asSequence().map { occurrence ->
            val source = occurrence.event
            val id = MessageDigest.getInstance("SHA-256").digest("${source.id}:${occurrence.startEpochMillis}".toByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            EventStore.toJson(source.copy(id = "day:$id", startEpochMillis = occurrence.startEpochMillis,
                repeatWeekly = false, sourceWeekly = source.showsWeeklyRepeat, note = ""))
        }
        val dayJson = boundedJson(dailyRows, 72_000)
        val upcoming = events.mapNotNull { WeeklyRecurrence.nextOccurrence(it, now, includeOngoing = true) }
            .sortedWith(compareBy({ it.startEpochMillis }, { it.event.id })).take(100)
        val nextJson = boundedJson(upcoming.asSequence().map { occurrence ->
            val event = occurrence.event
            EventStore.toJson(event.copy(startEpochMillis = occurrence.startEpochMillis, note = "")).apply {
                if (event.repeatWeekly) put("repeatAnchorEpochMillis", event.startEpochMillis)
            }
        }, 88_000 - dayJson.bytes)
        val request = PutDataMapRequest.create("/sade/events").apply {
            dataMap.putString("events", nextJson.json)
            dataMap.putString("todayEvents", dayJson.json)
            dataMap.putString("todayDate", today.toString())
            dataMap.putString("todayZoneId", zone.id)
            dataMap.putBoolean("todayComplete", dayJson.count == daily.size)
            dataMap.putInt("todayTotal", daily.size)
            dataMap.putLong("updatedAt", now)
        }.asPutDataRequest().setUrgent()
        runCatching {
            Wearable.getDataClient(context).putDataItem(request)
                .addOnFailureListener { Log.w("SadeWear", "Watch sync unavailable", it) }
        }.onFailure { Log.w("SadeWear", "Play services unavailable", it) }
        publishReminders(context)
    }

    private data class BoundedJson(val json: String, val count: Int, val bytes: Int)
    private fun boundedJson(rows: Sequence<JSONObject>, budget: Int): BoundedJson {
        val selected = ArrayList<String>()
        var used = 2
        for (row in rows) {
            val encoded = row.toString()
            val bytes = encoded.toByteArray(Charsets.UTF_8).size + if (selected.isEmpty()) 0 else 1
            if (used + bytes > budget) break
            selected += encoded; used += bytes
        }
        return BoundedJson(selected.joinToString(",", "[", "]"), selected.size, used)
    }
}
