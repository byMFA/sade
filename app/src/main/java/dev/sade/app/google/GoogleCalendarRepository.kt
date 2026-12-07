package dev.sade.app.google

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import dev.sade.app.data.EventStore
import dev.sade.core.CalendarEvent
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

data class GoogleCalendarAccount(val accountName: String, val calendarNames: List<String>)
data class GoogleCalendarStatus(
    val accountName: String?,
    val lastSyncMillis: Long,
    val eventCount: Int,
    val error: String?,
)

/** Optional read-only view of Google's calendars already synchronized onto this phone. */
object GoogleCalendarRepository {
    private const val PREFS = "sade_google_calendar_v1"
    private const val GOOGLE = "com.google"
    private const val MAX_INSTANCES = 10_000
    private const val MAX_CACHE_CHARACTERS = 6_000_000L
    private val lock = Any()
    private val refreshLock = Any()
    private var memoryRaw: String? = null
    private var memoryEvents: List<CalendarEvent> = emptyList()
    val revision = MutableStateFlow(0L)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun hasPermission(context: Context): Boolean = ContextCompat.checkSelfPermission(context,
        Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    fun isExternal(id: String): Boolean = id.startsWith(GoogleCalendarMapping.PREFIX)

    fun status(context: Context): GoogleCalendarStatus = synchronized(lock) {
        val p = prefs(context)
        val account = p.getString("account", null)
        GoogleCalendarStatus(account, p.getLong("last_sync", 0L),
            if (account != null && hasPermission(context)) p.getInt("event_count", 0) else 0,
            p.getString("error", null))
    }

    /** Pure cache read: safe while EventStore holds its own lock. Never queries a provider or calls back. */
    fun cachedAll(context: Context): List<CalendarEvent> {
        if (!hasPermission(context)) return emptyList()
        return synchronized(lock) {
            val p = prefs(context)
            if (p.getString("account", null) == null) return@synchronized emptyList()
            val raw = p.getString("events", "[]") ?: "[]"
            if (memoryRaw != raw) {
                memoryEvents = runCatching {
                    val rows = JSONArray(raw)
                    (0 until rows.length()).map { EventStore.fromJson(rows.getJSONObject(it)) }
                        .filter { isExternal(it.id) }.sortedBy { it.startEpochMillis }
                }.getOrDefault(emptyList())
                memoryRaw = raw
            }
            memoryEvents
        }
    }

    /** Only calendars the user has enabled for synchronization and display are offered. Call on IO. */
    fun accounts(context: Context): List<GoogleCalendarAccount> {
        if (!hasPermission(context)) return emptyList()
        return calendars(context, null).groupBy { it.accountName }.map { (account, rows) ->
            GoogleCalendarAccount(account, rows.map { it.name }.distinct().sorted())
        }.sortedBy { it.accountName.lowercase() }
    }

    /** Explicit user opt-in. Switching accounts first removes the previous account's cached plans. */
    fun connect(context: Context, accountName: String): GoogleCalendarStatus {
        require(hasPermission(context)) { "Takvim okuma izni gerekli." }
        require(accounts(context).any { it.accountName == accountName }) {
            "Bu hesapta eşitlenen Google takvimi bulunamadı. Takvim eşitlemesini açıp yeniden dene."
        }
        val changed = synchronized(lock) {
            val p = prefs(context)
            if (p.getString("account", null) == accountName) false else {
                check(p.edit().putString("account", accountName).putString("events", "[]")
                    .putInt("event_count", 0).putLong("last_sync", 0L).remove("error")
                    .putLong("generation", p.getLong("generation", 0L) + 1L).commit()) {
                    "Google bağlantısı kaydedilemedi. Yeniden dene."
                }
                memoryRaw = null
                revision.value += 1
                true
            }
        }
        if (changed) EventStore.onExternalChanged(context.applicationContext)
        GoogleCalendarSync.schedule(context)
        return refresh(context)
    }

    fun disconnect(context: Context) {
        clear(context, null)
        GoogleCalendarSync.cancel(context)
    }

    /** Refreshes the connected account only; failures never erase the user's independent local plans. */
    fun refresh(context: Context): GoogleCalendarStatus = synchronized(refreshLock) {
        val app = context.applicationContext
        val snapshot = synchronized(lock) {
            val p = prefs(app)
            p.getString("account", null)?.let { Connection(it, p.getLong("generation", 0L)) }
        } ?: return@synchronized status(app)
        if (!hasPermission(app)) {
            clear(app, "Takvim izni kapalı. Yeniden bağlamak için takvim okuma izni ver.", snapshot)
            GoogleCalendarSync.cancel(app)
            return@synchronized status(app)
        }
        try {
            val enabled = calendars(app, snapshot.accountName)
            val loaded = if (enabled.isEmpty()) JSONArray() else loadInstances(app, enabled)
            val error = if (enabled.isEmpty()) "Bu hesapta eşitlenen görünür takvim bulunamadı. Google Takvim eşitlemesini aç." else null
            val changed = synchronized(lock) {
                val p = prefs(app)
                if (!snapshot.matches(p.getString("account", null), p.getLong("generation", 0L))) false else {
                    val raw = loaded.toString()
                    val surfaceDay = LocalDate.now(ZoneId.systemDefault()).toString()
                    val changed = raw != p.getString("events", "[]") || surfaceDay != p.getString("surface_day", null)
                    val editor = p.edit().putString("events", raw).putInt("event_count", loaded.length())
                        .putLong("last_sync", System.currentTimeMillis()).putString("surface_day", surfaceDay)
                    if (error == null) editor.remove("error") else editor.putString("error", error)
                    if (!editor.commit()) throw IOException("Google takvimi kaydedilemedi.")
                    memoryRaw = null
                    revision.value += 1
                    changed
                }
            }
            if (changed) EventStore.onExternalChanged(app)
            GoogleCalendarSync.schedule(app)
        } catch (_: SecurityException) {
            clear(app, "Takvim izni kapalı. Yeniden bağlamak için takvim okuma izni ver.", snapshot)
            GoogleCalendarSync.cancel(app)
        } catch (failure: Exception) {
            synchronized(lock) {
                val p = prefs(app)
                if (snapshot.matches(p.getString("account", null), p.getLong("generation", 0L))) {
                    val message = if (failure is TooManyEvents) "Görünür Google takvimlerinde çok fazla etkinlik var. Daha az takvim seçip yeniden dene."
                        else "Google takvimi şu an okunamadı. Eşitlemeyi kontrol edip yeniden dene."
                    p.edit().putString("error", message).commit()
                    revision.value += 1
                }
            }
        }
        status(app)
    }

    /** Opens the original provider event; edits remain in Google Calendar rather than a local copy. */
    fun sourceIntent(context: Context, id: String): Intent? {
        if (!isExternal(id) || !hasPermission(context)) return null
        return synchronized(lock) {
            if (prefs(context).getString("account", null) == null) return@synchronized null
            runCatching {
                val rows = JSONArray(prefs(context).getString("events", "[]"))
                val item = (0 until rows.length()).asSequence().map { rows.getJSONObject(it) }
                    .firstOrNull { it.optString("id") == id } ?: return@runCatching null
                Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI,
                    item.getLong("provider_event_id")))
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, item.getLong("provider_begin"))
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, item.getLong("provider_end"))
            }.getOrNull()
        }
    }

    private fun clear(context: Context, error: String?, expected: Connection? = null) {
        val changed = synchronized(lock) {
            val p = prefs(context)
            if (expected != null && !expected.matches(p.getString("account", null), p.getLong("generation", 0L))) false else {
                val changed = p.getString("account", null) != null || p.getInt("event_count", 0) > 0
                val editor = p.edit().remove("account").remove("events").remove("event_count")
                    .remove("last_sync").remove("surface_day").putLong("generation", p.getLong("generation", 0L) + 1L)
                if (error == null) editor.remove("error") else editor.putString("error", error)
                check(editor.commit()) { "Google bağlantısı kaldırılamadı. Yeniden dene." }
                memoryRaw = null
                memoryEvents = emptyList()
                revision.value += 1
                changed
            }
        }
        if (changed) EventStore.onExternalChanged(context.applicationContext)
    }

    private data class Connection(val accountName: String, val generation: Long) {
        fun matches(account: String?, generation: Long) = accountName == account && this.generation == generation
    }
    private data class DeviceCalendar(val id: Long, val accountName: String, val name: String, val stableKey: String)
    private class TooManyEvents : IOException()

    private fun calendars(context: Context, account: String?): List<DeviceCalendar> {
        val projection = arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.NAME)
        var selection = "${CalendarContract.Calendars.ACCOUNT_TYPE} = ? AND ${CalendarContract.Calendars.VISIBLE} = 1 AND ${CalendarContract.Calendars.SYNC_EVENTS} = 1 AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
        val args = mutableListOf(GOOGLE, CalendarContract.Calendars.CAL_ACCESS_READ.toString())
        if (account != null) { selection += " AND ${CalendarContract.Calendars.ACCOUNT_NAME} = ?"; args += account }
        return context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, projection, selection,
            args.toTypedArray(), "${CalendarContract.Calendars.ACCOUNT_NAME} ASC, ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC")
            ?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        if (size >= 200) throw TooManyEvents()
                        val id = cursor.getLong(0)
                        val name = cursor.getString(2).orEmpty().ifBlank { "Google Takvim" }
                        val stable = cursor.getString(3).orEmpty().ifBlank { id.toString() }
                        add(DeviceCalendar(id, cursor.getString(1).orEmpty(), name, stable))
                    }
                }
            } ?: throw IOException("Takvim sağlayıcısı yanıt vermedi.")
    }

    private fun loadInstances(context: Context, calendars: List<DeviceCalendar>): JSONArray {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val first = today.minusDays(31)
        val until = today.plusDays(367)
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().apply {
            ContentUris.appendId(this, first.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            ContentUris.appendId(this, until.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        }.build()
        val projection = arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.RRULE,
            CalendarContract.Instances.DESCRIPTION, CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Events._SYNC_ID, CalendarContract.Instances.ORIGINAL_ID)
        val selection = "${CalendarContract.Instances.CALENDAR_ID} IN (${calendars.joinToString(",") { "?" }}) AND (${CalendarContract.Instances.STATUS} IS NULL OR ${CalendarContract.Instances.STATUS} != ?) AND (${CalendarContract.Instances.SELF_ATTENDEE_STATUS} IS NULL OR ${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ?)"
        val args = (calendars.map { it.id.toString() } + CalendarContract.Events.STATUS_CANCELED.toString() +
            CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED.toString()).toTypedArray()
        val byId = calendars.associateBy { it.id }
        val originalWeekly = HashMap<Long, Boolean>()
        val result = LinkedHashMap<String, JSONObject>()
        val encodedLengths = HashMap<String, Int>()
        var cacheCharacters = 2L // The surrounding JSON array brackets.
        context.contentResolver.query(uri, projection, selection, args,
            "${CalendarContract.Instances.BEGIN} ASC, ${CalendarContract.Instances.EVENT_ID} ASC")?.use { cursor ->
            var count = 0
            while (cursor.moveToNext()) {
                if (++count > MAX_INSTANCES) throw TooManyEvents()
                val calendar = byId[cursor.getLong(1)] ?: continue
                val providerId = cursor.getLong(0)
                val start = cursor.getLong(3)
                val end = cursor.getLong(4)
                val location = cursor.getString(8).orEmpty().take(1_000)
                val description = cursor.getString(7).orEmpty().take(8_000)
                val note = listOf(location, description).filter { it.isNotBlank() }.joinToString("\n\n")
                val rule = cursor.getString(6).orEmpty()
                val originalId = cursor.getLong(10)
                val weekly = isWeekly(rule) || (rule.isBlank() && originalId > 0 &&
                    originalWeekly.getOrPut(originalId) { originalIsWeekly(context, originalId, byId.keys) })
                val row = GoogleCalendarRow(calendar.accountName, calendar.stableKey,
                    cursor.getString(9).orEmpty().ifBlank { providerId.toString() }, providerId,
                    cursor.getString(2).orEmpty(), start, end, cursor.getInt(5) != 0,
                    weekly, note)
                GoogleCalendarMapping.map(row, first, until, zone).forEach { event ->
                    if (result.size >= MAX_INSTANCES && event.id !in result) throw TooManyEvents()
                    val entry = EventStore.toJson(event).apply {
                        put("provider_event_id", providerId); put("provider_begin", start); put("provider_end", end)
                    }
                    val length = entry.toString().length
                    val previousLength = encodedLengths[event.id]
                    val comma = if (previousLength == null && result.isNotEmpty()) 1L else 0L
                    val nextSize = cacheCharacters - (previousLength ?: 0) + length + comma
                    if (nextSize > MAX_CACHE_CHARACTERS) throw TooManyEvents()
                    result[event.id] = entry
                    encodedLengths[event.id] = length
                    cacheCharacters = nextSize
                }
            }
        } ?: throw IOException("Takvim sağlayıcısı yanıt vermedi.")
        return JSONArray().apply { result.values.forEach(::put) }
    }

    private val weeklyRule = Regex("(^|;)FREQ=WEEKLY(;|$)", RegexOption.IGNORE_CASE)
    private val interval = Regex("(^|;)INTERVAL=(\\d+)(;|$)", RegexOption.IGNORE_CASE)
    private fun isWeekly(rule: String): Boolean = weeklyRule.containsMatchIn(rule) &&
        (interval.find(rule)?.groupValues?.get(2)?.toIntOrNull() ?: 1) == 1

    private fun originalIsWeekly(context: Context, eventId: Long, calendarIds: Set<Long>): Boolean =
        context.contentResolver.query(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
            arrayOf(CalendarContract.Events.RRULE, CalendarContract.Events.CALENDAR_ID), null, null, null)?.use { cursor ->
            cursor.moveToFirst() && cursor.getLong(1) in calendarIds && isWeekly(cursor.getString(0).orEmpty())
        } ?: false
}
