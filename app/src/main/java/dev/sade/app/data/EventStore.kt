package dev.sade.app.data

import android.content.Context
import dev.sade.core.CalendarEvent
import dev.sade.core.EventPriority
import dev.sade.core.ReminderProfiles
import dev.sade.app.reminders.ReminderScheduler
import dev.sade.app.widget.SadeWidgetProvider
import dev.sade.app.widget.CalendarWidgets
import dev.sade.app.wear.WearSync
import dev.sade.app.google.GoogleCalendarRepository
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.ZoneId

/** A single local source of truth, shared by UI, widget, reminders, and watch. */
class EventStore(context: Context) {
    private val context = context.applicationContext
    private val preferences = this.context.getSharedPreferences("sade_events", Context.MODE_PRIVATE)

    fun all(): List<CalendarEvent> = synchronized(lock) {
        (localAll() + GoogleCalendarRepository.cachedAll(context))
            .distinctBy { it.id }.sortedBy { it.startEpochMillis }
    }

    private fun localAll(): List<CalendarEvent> {
        val raw = preferences.getString("events", "[]") ?: "[]"
        // A corrupt local file must never be silently replaced by an empty calendar.
        val array = JSONArray(raw)
        return (0 until array.length()).map { fromJson(array.getJSONObject(it)) }.sortedBy { it.startEpochMillis }
    }

    fun find(id: String): CalendarEvent? = all().find { it.id == id }

    fun savedColors(): List<Int> = synchronized(lock) { readPalette() }

    private fun readPalette(events: List<CalendarEvent>? = null): List<Int> {
        val stored = preferences.getString("event_palette_v2", null)
        val candidates = stored?.split(',')?.mapNotNull(String::toIntOrNull) ?: (
            (events ?: localAll()).mapNotNull { it.colorArgb ?: ReminderProfiles.legacyColor(it.priority) } +
                preferences.getStringSet("event_palette", emptySet()).orEmpty().mapNotNull(String::toIntOrNull).sorted()
            )
        return candidates.filter { it ushr 24 == 255 }.distinct().take(ReminderProfiles.MAX_COLORS)
    }

    /** Serializes reminder delivery with edits/deletion of the same saved series. */
    internal fun withCurrentEvent(id: String, action: (CalendarEvent?) -> Unit) = synchronized(lock) {
        action(find(id))
    }

    /** Keep nearest-event selection and acknowledgment consistent with every edit/delete. */
    internal fun <T> withAllEvents(action: (List<CalendarEvent>) -> T): T = synchronized(lock) {
        action(all())
    }

    fun upsert(event: CalendarEvent) {
        require(!GoogleCalendarRepository.isExternal(event.id)) { "Google etkinliğini Google Takvim’den düzenle." }
        require(event.title.isNotBlank() && event.title.length <= 300) { "Etkinlik adı gerekli." }
        require(event.durationMinutes in 1..10080) { "Etkinlik süresi geçersiz." }
        require(valid(event)) { "Etkinlik verisi geçersiz." }
        synchronized(lock) {
            val current = localAll()
            val colors = readPalette(current)
            val color = event.colorArgb
            if (color != null && color !in colors && current.find { it.id == event.id }?.colorArgb != color) {
                require(colors.size < ReminderProfiles.MAX_COLORS) { "10 renk doldu. Kayıtlı renklerden birini seç." }
            }
            save(current.filterNot { it.id == event.id } + event, colors)
        }
        refreshReminder(event.id)
        refreshSurfaces()
    }

    fun delete(id: String) {
        require(!GoogleCalendarRepository.isExternal(id)) { "Google etkinliğini Google Takvim’den düzenle." }
        synchronized(lock) { save(localAll().filterNot { it.id == id }) }
        refreshReminder(id)
        refreshSurfaces()
    }

    /** Undo must never erase an edit made after its snackbar was displayed. */
    fun undoIfUnchanged(id: String, expected: CalendarEvent?, replacement: CalendarEvent?): Boolean {
        synchronized(lock) {
            require(!GoogleCalendarRepository.isExternal(id))
            val current = localAll()
            if (current.find { it.id == id } != expected) return false
            require(replacement == null || replacement.id == id && valid(replacement))
            save(current.filterNot { it.id == id } + listOfNotNull(replacement))
        }
        refreshReminder(id)
        refreshSurfaces()
        return true
    }

    internal fun refreshReminder(id: String) = synchronized(lock) {
        runCatching {
            val current = find(id)
            if (current == null) ReminderScheduler.cancel(context, id)
            else ReminderScheduler.schedule(context, current)
        }
        Unit
    }

    fun exportJson(): String = synchronized(lock) { JSONArray().apply { localAll().forEach { put(toJson(it)) } }.toString(2) }

    fun importJson(raw: String): Int {
        require(raw.length <= 2_000_000) { "Yedek dosyası çok büyük." }
        val array = JSONArray(raw)
        require(array.length() <= 10_000) { "Yedekte çok fazla etkinlik var." }
        val imported = (0 until array.length()).map { fromJson(array.getJSONObject(it)) }
        require(imported.all { valid(it) && !GoogleCalendarRepository.isExternal(it.id) }) {
            "Yedekte geçersiz etkinlik var."
        }
        val added = synchronized(lock) {
            val existing = localAll()
            val count = imported.map { it.id }.distinct().count { id -> existing.none { it.id == id } }
            // An older backup cannot overwrite a plan that has since been edited.
            save((imported + existing).associateBy { it.id }.values.toList())
            count
        }
        runCatching { ReminderScheduler.rescheduleAll(context) }
        refreshSurfaces()
        return added
    }

    private fun save(events: List<CalendarEvent>, existingColors: List<Int> = readPalette()) {
        val json = JSONArray().apply { events.sortedBy { it.startEpochMillis }.forEach { put(toJson(it)) } }
        val palette = (existingColors + events.mapNotNull { it.colorArgb ?: ReminderProfiles.legacyColor(it.priority) })
            .distinct().take(ReminderProfiles.MAX_COLORS)
        if (!preferences.edit().putString("events", json.toString())
                .putString("event_palette_v2", palette.joinToString(",")).commit()) {
            throw IOException("Etkinlik kaydedilemedi. Lütfen yeniden dene.")
        }
        revision.value += 1
    }

    private fun refreshSurfaces() {
        // Surface failures must never turn a successful local save into an apparent failure.
        runCatching { SadeWidgetProvider.updateAll(context) }
        runCatching { CalendarWidgets.updateAll(context) }
        runCatching { WearSync.publish(context, all()) }
    }

    companion object {
        private val lock = Any()
        val revision = MutableStateFlow(0L)
        /** External cache commits notify every consumer after the provider lock has been released. */
        fun onExternalChanged(context: Context) {
            synchronized(lock) { revision.value += 1 }
            runCatching { ReminderScheduler.rescheduleAll(context) }
            EventStore(context).refreshSurfaces()
        }
        private fun valid(event: CalendarEvent) = event.id.isNotBlank() && event.id.length <= 100 &&
            event.title.isNotBlank() && event.title.length <= 300 && event.durationMinutes in 1..10080 &&
            (event.colorArgb?.let { it ushr 24 == 255 } ?: true) &&
            event.note.length <= 10_000 && event.startEpochMillis in 0L..32_503_680_000_000L &&
            event.repeatZoneId.length <= 100 && (!event.repeatWeekly || event.repeatZoneId.isBlank() ||
            runCatching { ZoneId.of(event.repeatZoneId) }.isSuccess)
        fun toJson(event: CalendarEvent) = JSONObject().apply {
            put("id", event.id); put("title", event.title)
            put("startEpochMillis", event.startEpochMillis)
            put("durationMinutes", event.durationMinutes); put("note", event.note)
            put("repeatWeekly", event.repeatWeekly); put("repeatZoneId", event.repeatZoneId)
            put("allDay", event.allDay); put("sourceWeekly", event.sourceWeekly)
            put("priority", event.priority.name)
            event.colorArgb?.let { put("colorArgb", it) }
        }
        fun fromJson(json: JSONObject) = CalendarEvent(
            id = json.getString("id"), title = json.getString("title"),
            startEpochMillis = json.getLong("startEpochMillis"),
            durationMinutes = json.optInt("durationMinutes", 60), note = json.optString("note", ""),
            repeatWeekly = json.optBoolean("repeatWeekly", false), repeatZoneId = json.optString("repeatZoneId", ""),
            allDay = json.optBoolean("allDay", false), sourceWeekly = json.optBoolean("sourceWeekly", false),
            priority = runCatching { EventPriority.valueOf(json.optString("priority", "DEFAULT")) }.getOrDefault(EventPriority.DEFAULT),
            colorArgb = json.optLong("colorArgb", 0).takeIf { it in Int.MIN_VALUE.toLong()..-1L }
                ?.toInt()?.takeIf { it ushr 24 == 255 },
        )
    }
}
