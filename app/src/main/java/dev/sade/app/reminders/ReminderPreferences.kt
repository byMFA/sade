package dev.sade.app.reminders

import android.content.Context
import dev.sade.app.widget.SadeWidgetProvider
import dev.sade.core.EventPriority
import dev.sade.core.ReminderKind
import dev.sade.core.ReminderProfile
import dev.sade.core.ReminderProfiles
import dev.sade.core.ReminderRule
import org.json.JSONArray
import org.json.JSONObject

/** Durable default, legacy and per-color reminder rules. */
class ReminderPreferences(context: Context) {
    private val app = context.applicationContext
    private val preferences = app.getSharedPreferences("sade_reminder_profiles_v1", Context.MODE_PRIVATE)

    fun profiles(): List<ReminderProfile> = synchronized(lock) { read() }

    fun profile(priority: EventPriority, colorArgb: Int? = null): ReminderProfile =
        ReminderProfiles.profile(priority, profiles(), colorArgb)

    /** Invoke on the settings screen's IO coroutine; no scheduler/event lock is held on commit. */
    fun save(profile: ReminderProfile) {
        val normalized = ReminderProfiles.normalize(profile)
        synchronized(lock) {
            val current = read()
            val replaces: (ReminderProfile) -> Boolean = { existing ->
                existing.colorArgb == normalized.colorArgb &&
                    (normalized.colorArgb != null || existing.priority == normalized.priority)
            }
            require(normalized.colorArgb == null || current.any(replaces) ||
                current.count { it.colorArgb != null } < ReminderProfiles.MAX_COLORS) { "10 renk için ayar kaydedilebilir." }
            write(current.filterNot(replaces) + normalized)
        }
        changed()
    }

    fun reset(priority: EventPriority, colorArgb: Int? = null) = save(ReminderProfiles.default(priority, colorArgb))

    private fun read(): List<ReminderProfile> {
        val raw = preferences.getString("profiles", null) ?: return ReminderProfiles.defaults()
        val decoded = runCatching {
            val root = JSONObject(raw)
            require(root.getInt("version") == 1)
            val values = root.getJSONArray("profiles")
            require(values.length() <= EventPriority.entries.size + ReminderProfiles.MAX_COLORS)
            (0 until values.length()).mapNotNull { index ->
                runCatching { ReminderProfileJson.decode(values.getJSONObject(index)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
        return ReminderProfiles.normalized(decoded)
    }

    private fun write(profiles: List<ReminderProfile>) {
        val root = JSONObject().put("version", 1).put("profiles", JSONArray().apply {
            profiles.forEach { put(ReminderProfileJson.encode(it)) }
        })
        check(preferences.edit().putString("profiles", root.toString()).commit()) { "Hatırlatma ayarı kaydedilemedi." }
    }

    private fun changed() {
        ReminderScheduler.rescheduleAll(app)
        ReminderScheduler.revision.value += 1L
        runCatching { SadeWidgetProvider.updateAll(app) }
    }

    companion object { private val lock = Any() }
}

/** Stable field names are shared with the reminder DataItem encoder. */
object ReminderProfileJson {
    fun encode(profile: ReminderProfile): JSONObject = JSONObject()
        .put("priority", profile.priority.name)
        .put("urgentBeforeMinutes", profile.urgentBeforeMinutes)
        .put("rules", JSONArray().apply { profile.rules.forEach { put(encodeRule(it)) } })
        .apply { profile.colorArgb?.let { put("colorArgb", it) } }

    fun encodeRule(rule: ReminderRule): JSONObject = JSONObject().put("id", rule.id)
        .put("kind", rule.kind.name).put("minutesBefore", rule.minutesBefore).put("repeatMinutes", rule.repeatMinutes)

    fun decode(value: JSONObject): ReminderProfile {
        val priority = EventPriority.valueOf(value.getString("priority"))
        val values = value.getJSONArray("rules")
        require(values.length() <= ReminderProfiles.MAX_RULES)
        val rules = (0 until values.length()).map { index ->
            val rule = values.getJSONObject(index)
            ReminderRule(rule.getString("id"), ReminderKind.valueOf(rule.getString("kind")),
                rule.getInt("minutesBefore"), rule.optInt("repeatMinutes", 0))
        }
        val color = if (value.has("colorArgb")) value.getInt("colorArgb").also { require(it ushr 24 == 255) } else null
        return ReminderProfiles.normalize(ReminderProfile(priority, rules, value.getInt("urgentBeforeMinutes"), color))
    }
}
