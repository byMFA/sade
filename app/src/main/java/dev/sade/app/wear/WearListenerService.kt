package dev.sade.app.wear

import android.content.Context
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import dev.sade.app.data.EventStore
import dev.sade.app.reminders.ReminderScheduler
import dev.sade.core.ParseResult
import dev.sade.app.prayer.EventCommandResolver
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Idempotent command handling: the watch displays success only after this phone saves. */
class WearListenerService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == "/sade/request-sync") WearSync.publish(this, EventStore(this).all())
    }

    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            val path = event.dataItem.uri.path ?: continue
            if (path.startsWith("/sade/awareness/")) {
                val id = path.removePrefix("/sade/awareness/")
                if (!id.matches(Regex("[a-zA-Z0-9-]{1,80}"))) continue
                val data = runCatching { DataMapItem.fromDataItem(event.dataItem).dataMap }.getOrNull() ?: continue
                val result = synchronized(commandLock) { handleAwareness(id, data.getString("occurrenceKey").orEmpty(),
                    data.getLong("createdAt"), data.getString("sourceId").orEmpty()) }
                val reply = PutDataMapRequest.create("/sade/awareness-result/$id").apply {
                    dataMap.putString("result", result.toString())
                    dataMap.putLong("updatedAt", System.currentTimeMillis())
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(this).putDataItem(reply)
                WearSync.publishReminders(this)
                continue
            }
            if (!path.startsWith("/sade/command/")) continue
            val id = path.removePrefix("/sade/command/")
            if (!id.matches(Regex("[a-zA-Z0-9-]{1,80}"))) continue
            val data = DataMapItem.fromDataItem(event.dataItem).dataMap
            val text = data.getString("text") ?: ""
            val createdAt = data.getLong("createdAt")
            val zoneId = data.getString("zoneId") ?: ZoneId.systemDefault().id
            val result = synchronized(commandLock) { handleCommand(id, text, createdAt, zoneId) }
            publishResult(id, result)
        }
    }

    private fun handleAwareness(id: String, key: String, createdAt: Long, sourceId: String): JSONObject {
        val preferences = getSharedPreferences("sade_wear_awareness_receipts", Context.MODE_PRIVATE)
        val fingerprint = "$sourceId|$key|$createdAt"
        preferences.getString(id, null)?.let { raw ->
            val stored = runCatching { JSONObject(raw) }.getOrNull()
            if (stored?.optString("fingerprint") == fingerprint) return stored.getJSONObject("result")
        }
        val result = runCatching {
            require(sourceId == WearSync.reminderSourceId(this)) { "Telefon bağlantısı değişti. Planları yeniden eşitle." }
            require(key.matches(Regex("v1:[0-9a-f]{64}"))) { "Planın onay bilgisi geçersiz." }
            require(createdAt > 0 && createdAt <= System.currentTimeMillis() + 300_000L) { "Saatin tarih ve saat ayarını kontrol et." }
            val accepted = ReminderScheduler.acknowledge(this, key)
            JSONObject().put("ok", accepted).put("message", if (accepted) "Farkındasın. Uyarılar kapatıldı." else "En yakın plan değişti. Planları yeniden eşitle.")
        }.getOrElse { JSONObject().put("ok", false).put("message", it.message ?: "Onay kaydedilemedi. Yeniden dene.") }
            .put("occurrenceKey", key).put("sourceId", WearSync.reminderSourceId(this))
            .put("revision", WearSync.reminderRevision(this))
        preferences.edit().putString(id, JSONObject().put("fingerprint", fingerprint).put("result", result).toString()).commit()
        // Keep replay receipts bounded without discarding the current request's idempotency record.
        if (preferences.all.size > 500) preferences.edit().apply {
            preferences.all.keys.filter { it != id }.take(preferences.all.size - 400).forEach(::remove)
        }.commit()
        return result
    }

    private fun handleCommand(id: String, text: String, createdAt: Long, zoneId: String): JSONObject {
        val preferences = getSharedPreferences("sade_wear_commands", Context.MODE_PRIVATE)
        preferences.getString(id, null)?.let { return JSONObject(it) }
        // If Android killed the service immediately after EventStore committed, the stable
        // ID proves the event was already saved. Do not reparse "tomorrow" on a retry.
        EventStore(this).find("wear-$id")?.let { existing ->
            return JSONObject().put("ok", true).put("message", "${existing.title} eklendi.").also {
                preferences.edit().putString(id, it.toString()).commit()
            }
        }
        val result = runCatching {
            require(text.isNotBlank() && text.length <= 1_000) { "Komut anlaşılamadı. Daha kısa söyle." }
            require(createdAt > 0 && createdAt <= System.currentTimeMillis() + 300_000) {
                "Saatin tarih ve saat ayarını kontrol et."
            }
            // Relative dates belong to the time the user spoke, even when delivered later.
            val spokenAt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(createdAt), ZoneId.of(zoneId))
            when (val parsed = EventCommandResolver(this).parse(text, spokenAt)) {
                is ParseResult.NeedsInput -> JSONObject().put("ok", false).put("message", parsed.message)
                is ParseResult.Success -> {
                    require(parsed.event.startEpochMillis > System.currentTimeMillis()) {
                        "Etkinliğin saati geçmiş. Yeni bir tarih söyle."
                    }
                    val event = parsed.event.copy(id = "wear-$id")
                    EventStore(this).upsert(event)
                    JSONObject().put("ok", true).put("message", "${event.title} eklendi.")
                }
            }
        }.getOrElse { JSONObject().put("ok", false).put("message", it.message ?: "Kaydedilemedi. Telefonda yeniden dene.") }
        // A stable event ID also protects against a crash between saving and remembering the receipt.
        preferences.edit().putString(id, result.toString()).commit()
        return result
    }

    private fun publishResult(id: String, result: JSONObject) {
        val request = PutDataMapRequest.create("/sade/result/$id").apply {
            dataMap.putString("result", result.toString())
            dataMap.putLong("updatedAt", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(this).putDataItem(request)
    }

    companion object { private val commandLock = Any() }
}
