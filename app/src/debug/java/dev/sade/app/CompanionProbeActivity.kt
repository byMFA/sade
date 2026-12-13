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
            "color_palette" -> return JSONObject().put("colors", org.json.JSONArray(dev.sade.app.data.EventStore(this).savedColors()))
            "color_plan" -> {
                val event = dev.sade.core.CalendarEvent(id = data.getString("id"), title = data.optString("title", "Renk denemesi"),
                    startEpochMillis = System.currentTimeMillis() + 86_400_000L, colorArgb = data.getInt("colorArgb"))
                val saved = runCatching { dev.sade.app.data.EventStore(this).upsert(event) }
                return JSONObject().put("saved", saved.isSuccess).put("message", saved.exceptionOrNull()?.message)
            }
            "color_rules" -> {
                val profiles = dev.sade.app.reminders.ReminderPreferences(this)
                val color = if (data.has("colorArgb")) data.getInt("colorArgb") else null
                val profile = profiles.profile(dev.sade.core.EventPriority.DEFAULT, color)
                return dev.sade.app.reminders.ReminderProfileJson.encode(profile)
            }
            "calendar_backup" -> return JSONObject().put("events", dev.sade.app.data.EventStore(this).exportJson())
                .put("enabled", dev.sade.app.reminders.ReminderScheduler.isEnabled(this))
            "calendar_fixture" -> {
                val count = data.getInt("count").also { require(it in 0..500) }
                dev.sade.app.reminders.ReminderScheduler.setEnabled(this, false)
                val original = org.json.JSONArray(dev.sade.app.data.EventStore(this).exportJson())
                val fixture = org.json.JSONArray()
                for (i in 0 until original.length()) if (!original.getJSONObject(i).getString("id").startsWith("widget-v094-"))
                    fixture.put(original.getJSONObject(i))
                val date = java.time.LocalDate.now()
                val zone = java.time.ZoneId.systemDefault()
                repeat(count) { index ->
                    val number = (index + 1).toString().padStart(3, '0')
                    val title = if (index == count - 1 && count > 4) "Plan $number · Uzun etkinlik adının tamamı da görünmeli"
                        else "Plan $number"
                    fixture.put(dev.sade.app.data.EventStore.toJson(dev.sade.core.CalendarEvent(
                        id = "widget-v094-$number", title = title,
                        startEpochMillis = date.atTime(6, 0).plusMinutes(index.toLong()).atZone(zone).toInstant().toEpochMilli(),
                        priority = if (index % 2 == 0) dev.sade.core.EventPriority.RED else dev.sade.core.EventPriority.DEFAULT,
                        repeatWeekly = index % 2 == 1, repeatZoneId = zone.id)))
                }
                check(getSharedPreferences("sade_events", MODE_PRIVATE).edit().putString("events", fixture.toString()).commit())
                dev.sade.app.data.EventStore.onExternalChanged(this)
                return JSONObject().put("count", count).put("date", date.toString())
            }
            "calendar_restore" -> {
                val events = org.json.JSONArray(data.getString("events")).toString()
                check(getSharedPreferences("sade_events", MODE_PRIVATE).edit().putString("events", events).commit())
                dev.sade.app.reminders.ReminderScheduler.setEnabled(this, data.getBoolean("enabled"))
                dev.sade.app.data.EventStore.onExternalChanged(this)
                return JSONObject().put("restored", true)
            }
            "calendar_edit" -> {
                val store = dev.sade.app.data.EventStore(this)
                val id = data.getString("id").also { require(it.startsWith("widget-v094-")) }
                if (data.optBoolean("delete")) store.delete(id)
                else store.find(id)?.let { store.upsert(it.copy(title = data.getString("title"))) }
                return JSONObject().put("ok", true)
            }
            "calendar_widgets" -> return JSONObject().put("ids", org.json.JSONArray(
                android.appwidget.AppWidgetManager.getInstance(this).getAppWidgetIds(
                    android.content.ComponentName(this, dev.sade.app.widget.WeekCalendarWidgetProvider::class.java)).toList()))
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
