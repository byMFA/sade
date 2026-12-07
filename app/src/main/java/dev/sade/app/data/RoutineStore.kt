package dev.sade.app.data

import android.content.Context
import dev.sade.core.RoutineItem
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Routines are separate from calendar events, widgets, reminders and watch transport. */
class RoutineStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("sade_routines", Context.MODE_PRIVATE)

    fun all(): List<RoutineItem> = synchronized(lock) {
        val array = JSONArray(preferences.getString("items", "[]") ?: "[]")
        (0 until array.length()).map { fromJson(array.getJSONObject(it)) }
            .also { require(it.all(::valid)) { "Rutin verisi geçersiz." } }
            .sortedBy { it.timeMinutes ?: 1440 }
    }

    fun find(id: String): RoutineItem? = all().find { it.id == id }

    fun upsert(item: RoutineItem) = synchronized(lock) {
        require(valid(item)) { "Rutin adı veya saat geçersiz." }
        save(all().filterNot { it.id == item.id } + item)
    }

    fun delete(id: String) = synchronized(lock) {
        save(all().filterNot { it.id == id })
    }

    /** Used for edits and undo; a stale action cannot erase a newer change. */
    fun undoIfUnchanged(id: String, expected: RoutineItem?, replacement: RoutineItem?): Boolean = synchronized(lock) {
        val current = all()
        if (current.find { it.id == id } != expected) return@synchronized false
        require(replacement == null || replacement.id == id && valid(replacement))
        save(current.filterNot { it.id == id } + listOfNotNull(replacement))
        true
    }

    fun exportJson(): String = JSONArray().apply { all().forEach { put(toJson(it)) } }.toString(2)

    /** Merge without overwriting routines edited after the backup was created. */
    fun importJson(raw: String): Int {
        require(raw.length <= 2_000_000) { "Rutin yedeği çok büyük." }
        val array = JSONArray(raw)
        require(array.length() <= 10_000) { "Yedekte çok fazla rutin var." }
        val incoming = (0 until array.length()).map { fromJson(array.getJSONObject(it)) }
        require(incoming.all(::valid)) { "Yedekte geçersiz rutin var." }
        return synchronized(lock) {
            val existing = all()
            val ids = existing.map { it.id }.toSet()
            val added = incoming.map { it.id }.distinct().count { it !in ids }
            save((incoming + existing).associateBy { it.id }.values.toList())
            added
        }
    }

    private fun save(items: List<RoutineItem>) {
        val array = JSONArray().apply { items.sortedBy { it.timeMinutes ?: 1440 }.forEach { put(toJson(it)) } }
        if (!preferences.edit().putString("items", array.toString()).commit()) {
            throw IOException("Rutin kaydedilemedi. Lütfen yeniden dene.")
        }
        revision.value += 1
    }

    companion object {
        private val lock = Any()
        val revision = MutableStateFlow(0L)

        private fun valid(item: RoutineItem) = item.id.isNotBlank() && item.id.length <= 100 &&
            item.title.isNotBlank() && item.title.length <= 300 &&
            (item.timeMinutes?.let { it in 0..1439 } ?: true)

        private fun toJson(item: RoutineItem) = JSONObject().apply {
            put("id", item.id); put("title", item.title)
            put("timeMinutes", item.timeMinutes ?: JSONObject.NULL)
        }

        private fun fromJson(json: JSONObject) = RoutineItem(
            id = json.getString("id"), title = json.getString("title"),
            timeMinutes = if (json.isNull("timeMinutes")) null else json.getInt("timeMinutes")
        )
    }
}
