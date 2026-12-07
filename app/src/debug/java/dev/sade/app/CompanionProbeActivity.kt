package dev.sade.app
import android.app.Activity
import android.os.Bundle
import org.json.JSONObject
import java.io.File

/** Disposable-emulator probe; this source set is never part of a release APK. */
class CompanionProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val op = intent.getStringExtra("op").orEmpty()
        val nonce = intent.getStringExtra("nonce").orEmpty()
        val payload = intent.getStringExtra("payload").orEmpty()
        Thread {
            val result = runCatching { execute(op, payload) }.getOrElse { JSONObject().put("error", it.toString()) }
            result.put("nonce", nonce)
            File(cacheDir, "companion-probe.json").writeText(result.toString())
            runOnUiThread { finish() }
        }.start()
    }
    private fun execute(op: String, raw: String): JSONObject {
        val data = if (raw.isBlank()) JSONObject() else JSONObject(raw)
        when (op) {
            "prayer_pin" -> {
                val manager = android.appwidget.AppWidgetManager.getInstance(this)
                val component = android.content.ComponentName(this, dev.sade.app.widget.PrayerWidgetProvider::class.java)
                return JSONObject().put("supported", manager.isRequestPinAppWidgetSupported)
                    .put("requested", manager.requestPinAppWidget(component, null, null))
            }
            "prayer_widgets" -> {
                val ids = android.appwidget.AppWidgetManager.getInstance(this).getAppWidgetIds(
                    android.content.ComponentName(this, dev.sade.app.widget.PrayerWidgetProvider::class.java))
                return JSONObject().put("ids", org.json.JSONArray(ids.toList()))
            }
            "prayer_select" -> {
                val city = dev.sade.app.prayer.PrayerCities.find(data.getInt("id")) ?: error("Unknown place")
                dev.sade.app.prayer.PrayerRepository(this).selectCity(city)
                dev.sade.app.prayer.PrayerUpdates.onLocationChanged(this)
                return JSONObject().put("id", city.id).put("place", city.displayName).put("prayerId", city.prayerId)
            }
            "prayer_day", "prayer_cached" -> {
                val repository = dev.sade.app.prayer.PrayerRepository(this)
                val city = repository.selectedCity() ?: error("No prayer place selected")
                val date = data.optString("date").takeIf { it.isNotBlank() }?.let(java.time.LocalDate::parse)
                    ?: java.time.LocalDate.now(dev.sade.app.prayer.PrayerZone)
                val day = if (op == "prayer_cached") repository.cachedDay(city, date)
                    else repository.getDay(city, date, data.optBoolean("force"))
                if (day == null) return JSONObject().put("cached", false)
                return JSONObject().put("date", day.date.toString()).put("place", day.city.displayName)
                    .put("fetchedAt", day.fetchedAt).put("fromCache", day.fromCache).put("refreshError", day.refreshError)
                    .put("times", JSONObject().apply { day.times.forEach { (key, value) -> put(key.name, value.toString()) } })
            }
            "prayer_tick" -> {
                dev.sade.app.prayer.PrayerUpdates.updateFromCache(this)
                return JSONObject().put("ok", true)
            }
            "prayer_lock" -> {
                dev.sade.app.prayer.PrayerUpdates.setLockScreenEnabled(this, data.getBoolean("enabled"))
                return JSONObject().put("enabled", dev.sade.app.prayer.PrayerUpdates.isLockScreenEnabled(this))
            }
            "prayer_notice" -> {
                val notice = getSystemService(android.app.NotificationManager::class.java).activeNotifications
                    .firstOrNull { it.id == dev.sade.app.prayer.PrayerUpdates.NOTIFICATION_ID }?.notification
                    ?: return JSONObject().put("shown", false)
                return JSONObject().put("shown", true).put("visibility", notice.visibility).put("channel", notice.channelId)
                    .put("target", notice.`when`)
                    .put("chronometer", notice.extras.getBoolean(android.app.Notification.EXTRA_SHOW_CHRONOMETER))
                    .put("countdown", notice.extras.getBoolean(android.app.Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
                    .put("title", notice.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString())
                    .put("text", notice.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString())
                    .put("place", notice.extras.getCharSequence(android.app.Notification.EXTRA_SUB_TEXT)?.toString())
                    .put("body", notice.extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.toString())
            }
            "clipboard" -> {
                getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(
                    android.content.ClipData.newPlainText("sade test", data.getString("text")))
                return JSONObject().put("ok", true)
            }
            "parse" -> {
                val now = data.optString("now").takeIf { it.isNotBlank() }?.let(java.time.ZonedDateTime::parse)
                    ?: java.time.ZonedDateTime.now()
                return when (val parsed = dev.sade.app.prayer.EventCommandResolver(this).parse(data.getString("text"), now)) {
                    is dev.sade.core.ParseResult.NeedsInput -> JSONObject().put("ok", false).put("message", parsed.message)
                    is dev.sade.core.ParseResult.Success -> {
                        val event = parsed.event.copy(id = data.optString("id").ifBlank { parsed.event.id })
                        if (data.optBoolean("save")) dev.sade.app.data.EventStore(this).upsert(event)
                        JSONObject().put("ok", true).put("event", dev.sade.app.data.EventStore.toJson(event))
                    }
                }
            }
            "enabled" -> {
                dev.sade.app.reminders.ReminderScheduler.setEnabled(this, data.getBoolean("enabled"))
                return JSONObject().put("enabled", dev.sade.app.reminders.ReminderScheduler.isEnabled(this))
            }
            "status" -> {
                val state = dev.sade.app.reminders.ReminderScheduler.status(this)
                return JSONObject().put("key", state.occurrenceKey).put("acknowledged", state.acknowledged)
                    .put("urgent", state.urgent != null).put("alarm", state.alarm != null)
                    .put("enabled", dev.sade.app.reminders.ReminderScheduler.isEnabled(this))
            }
            "snapshot" -> {
                val revision = data.optLong("revision", 10000L)
                val snapshot = dev.sade.app.reminders.ReminderScheduler.companionSnapshot(this,
                    dev.sade.app.wear.WearSync.reminderSourceId(this), revision)
                val method = dev.sade.app.wear.WearSync::class.java.getDeclaredMethod("encodeReminderSnapshot", dev.sade.core.CompanionReminderSnapshot::class.java)
                method.isAccessible = true
                return JSONObject(method.invoke(dev.sade.app.wear.WearSync, snapshot) as String)
            }
            "ack" -> {
                val listener = dev.sade.app.wear.WearListenerService()
                val attach = android.content.ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", android.content.Context::class.java)
                attach.isAccessible = true; attach.invoke(listener, applicationContext)
                val method = dev.sade.app.wear.WearListenerService::class.java.getDeclaredMethod("handleAwareness", String::class.java, String::class.java, java.lang.Long.TYPE, String::class.java)
                method.isAccessible = true
                return method.invoke(listener, data.getString("id"), data.getString("occurrenceKey"), data.getLong("createdAt"), data.getString("sourceId")) as JSONObject
            }
            else -> error("Unknown probe")
        }
    }
}
