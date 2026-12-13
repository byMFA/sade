package dev.sade.wear

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import dev.sade.core.EventPriority
import dev.sade.core.CalendarEvent
import dev.sade.wear.reminders.WatchReminders
import dev.sade.core.WeeklyRecurrence
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.time.ZoneId
import java.time.LocalDate

/** Cache survives app closures; queued commands are never presented as confirmed saves. */
class WatchRepository(context: Context) {
    private val context = context.applicationContext
    private val preferences = this.context.getSharedPreferences("sade_watch", Context.MODE_PRIVATE)

    fun events(): List<CalendarEvent> {
        val now = System.currentTimeMillis()
        return storedEvents("events", preserveWeeklyAnchor = true).mapNotNull { event ->
            // Cached weekly plans continue to advance while the phone is disconnected.
            WeeklyRecurrence.nextOccurrence(event, now, includeOngoing = true)?.let { occurrence ->
                event.copy(startEpochMillis = occurrence.startEpochMillis)
            }
        }.sortedWith(compareBy<CalendarEvent> { it.startEpochMillis }.thenByDescending { it.priority.rank }.thenBy { it.id })
    }

    /** The dedicated snapshot includes events which finished earlier today. */
    fun todayEvents(day: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<CalendarEvent> {
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        if (hasDailySnapshot(day)) {
            // An empty snapshot is authoritative; do not resurrect deleted events from older cache.
            return storedEvents("todayEvents", preserveWeeklyAnchor = false)
                .filter { it.startEpochMillis >= from && it.startEpochMillis < until }
                .distinctBy { it.id to it.startEpochMillis }
                .sortedWith(compareBy<CalendarEvent> { it.startEpochMillis }.thenByDescending { it.priority.rank }.thenBy { it.id })
        }
        return storedEvents("events", preserveWeeklyAnchor = true).flatMap { event ->
            WeeklyRecurrence.occurrencesBetween(event, from, until).map { occurrence ->
                event.copy(startEpochMillis = occurrence.startEpochMillis, repeatWeekly = false)
            }
        }.distinctBy { it.id to it.startEpochMillis }
            .sortedWith(compareBy<CalendarEvent> { it.startEpochMillis }.thenByDescending { it.priority.rank }.thenBy { it.id })
    }

    fun todayComplete(day: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (!hasDailySnapshot(day) || !preferences.getBoolean("todayComplete", true)) return false
        return runCatching {
            val sourceZone = ZoneId.of(preferences.getString("todayZoneId", zone.id))
            val sourceDay = LocalDate.parse(preferences.getString("todayDate", ""))
            sourceDay.atStartOfDay(sourceZone).toInstant() <= day.atStartOfDay(zone).toInstant() &&
                sourceDay.plusDays(1).atStartOfDay(sourceZone).toInstant() >= day.plusDays(1).atStartOfDay(zone).toInstant()
        }.getOrDefault(false)
    }

    fun todayTotal(): Int = preferences.getInt("todayTotal", 0)
    private fun hasDailySnapshot(day: LocalDate) = preferences.contains("todayEvents") &&
        preferences.getString("todayDate", "") == day.toString()

    private fun storedEvents(key: String, preserveWeeklyAnchor: Boolean): List<CalendarEvent> = runCatching {
        val array = JSONArray(preferences.getString(key, "[]"))
        require(array.length() <= 500)
        (0 until array.length()).map { index ->
            array.getJSONObject(index).let {
                val weekly = preserveWeeklyAnchor && it.optBoolean("repeatWeekly", false)
                val color = when (val value = it.opt("colorArgb")) {
                    is Int -> value
                    is Long -> value.toInt().takeIf { color -> color.toLong() == value }
                    else -> null
                }?.takeIf { color -> color ushr 24 == 0xFF }
                CalendarEvent(
                    id = it.getString("id"), title = it.getString("title"),
                    startEpochMillis = if (weekly) it.optLong("repeatAnchorEpochMillis", it.getLong("startEpochMillis"))
                        else it.getLong("startEpochMillis"),
                    durationMinutes = it.optInt("durationMinutes", 60), note = it.optString("note", ""),
                    repeatWeekly = weekly, repeatZoneId = it.optString("repeatZoneId", ""),
                    allDay = it.optBoolean("allDay", false), sourceWeekly = it.optBoolean("sourceWeekly", false),
                    priority = EventPriority.fromName(it.optString("priority")),
                    colorArgb = color,
                )
            }
        }.filter { it.id.isNotBlank() && it.title.isNotBlank() }
    }.getOrDefault(emptyList())

    fun pendingCount(): Int = pending().length()
    fun status(): String = preferences.getString("status", "") ?: ""
    fun updatedAt(): Long = preferences.getLong("updatedAt", 0)

    fun enqueue(text: String) {
        synchronized(lock) {
            val commands = pending()
            require(commands.length() < 20) { "Bekleyen komutlar var. Önce telefonu bağla." }
            val id = UUID.randomUUID().toString()
            commands.put(id, JSONObject().put("text", text).put("createdAt", System.currentTimeMillis())
                .put("zoneId", ZoneId.systemDefault().id))
            check(preferences.edit().putString("pending", commands.toString())
                .putString("status", "Telefon onayı bekleniyor.").commit()) { "Komut saklanamadı. Tekrar dene." }
        }
        retryPending()
    }

    fun retryPending() {
        WatchReminders.retryAcknowledgements(context)
        val commands = synchronized(lock) { pending() }
        for (id in commands.keys()) {
            val command = commands.getJSONObject(id)
            val request = PutDataMapRequest.create("/sade/command/$id").apply {
                dataMap.putString("text", command.getString("text"))
                dataMap.putLong("createdAt", command.getLong("createdAt"))
                dataMap.putString("zoneId", command.optString("zoneId", ZoneId.systemDefault().id))
                dataMap.putLong("attemptAt", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            runCatching { Wearable.getDataClient(context).putDataItem(request) }
        }
    }

    fun consume(item: DataItem): Boolean {
        val path = item.uri.path ?: return false
        if (path == "/sade/reminders" || path.startsWith("/sade/awareness-result/")) return WatchReminders.consume(context, item)
        val data = runCatching { DataMapItem.fromDataItem(item).dataMap }.getOrNull() ?: return false
        if (path == "/sade/events") {
            val raw = data.getString("events") ?: return false
            if (runCatching { JSONArray(raw) }.isFailure) return false
            val daily = data.getString("todayEvents")
            val dailyDate = data.getString("todayDate")
            if (daily != null && runCatching {
                    require(JSONArray(daily).length() <= 500)
                    LocalDate.parse(dailyDate)
                }.isFailure) return false
            val edit = preferences.edit().putString("events", raw).putLong("updatedAt", data.getLong("updatedAt"))
            if (daily != null && dailyDate != null) {
                edit.putString("todayEvents", daily).putString("todayDate", dailyDate)
                    .putString("todayZoneId", data.getString("todayZoneId", ZoneId.systemDefault().id))
                    .putBoolean("todayComplete", data.getBoolean("todayComplete", true))
                    .putInt("todayTotal", data.getInt("todayTotal", JSONArray(daily).length()))
            } else {
                edit.remove("todayEvents").remove("todayDate").remove("todayZoneId")
                    .remove("todayComplete").remove("todayTotal")
            }
            edit.apply()
            SadeTileService.requestUpdate(context)
            return true
        }
        if (path.startsWith("/sade/result/")) {
            val id = path.removePrefix("/sade/result/")
            val raw = data.getString("result") ?: return false
            val result = runCatching { JSONObject(raw) }.getOrNull() ?: return false
            synchronized(lock) {
                val commands = pending()
                if (!commands.has(id)) return false
                commands.remove(id)
                preferences.edit().putString("pending", commands.toString())
                    .putString("status", result.optString("message", "Telefon yanıtladı.")).commit()
            }
            // Results remain on the phone; deleting the watch-owned command prevents stale queue growth.
            runCatching {
                Wearable.getDataClient(context).deleteDataItems(item.uri)
                Wearable.getNodeClient(context).localNode.addOnSuccessListener { node ->
                    val uri = Uri.Builder().scheme("wear").authority(node.id).path("/sade/command/$id").build()
                    Wearable.getDataClient(context).deleteDataItems(uri)
                }
            }
            SadeTileService.requestUpdate(context)
            return true
        }
        return false
    }

    private fun pending(): JSONObject = runCatching {
        JSONObject(preferences.getString("pending", "{}") ?: "{}")
    }.getOrDefault(JSONObject())

    companion object { private val lock = Any() }
}
