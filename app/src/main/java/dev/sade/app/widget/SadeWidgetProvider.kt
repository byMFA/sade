package dev.sade.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import dev.sade.app.MainActivity
import dev.sade.app.R
import dev.sade.app.data.EventStore
import dev.sade.app.reminders.ReminderScheduler
import dev.sade.app.speech.TodayReadoutService
import dev.sade.core.EventColors
import dev.sade.core.EventPriority
import dev.sade.core.UpcomingAgenda
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class SadeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = updateAll(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        updateAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == REFRESH) updateAll(context)
    }

    override fun onDisabled(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(refreshIntent(context))
    }

    companion object {
        private const val REFRESH = "dev.sade.app.widget.REFRESH"
        private val tr = Locale.forLanguageTag("tr-TR")
        private val rows = listOf(R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3, R.id.widget_row_4, R.id.widget_row_5, R.id.widget_row_6)
        private val titles = listOf(R.id.widget_title_1, R.id.widget_title_2, R.id.widget_title_3, R.id.widget_title_4, R.id.widget_title_5, R.id.widget_title_6)
        private val times = listOf(R.id.widget_time_1, R.id.widget_time_2, R.id.widget_time_3, R.id.widget_time_4, R.id.widget_time_5, R.id.widget_time_6)
        private val days = listOf(R.id.widget_day_1, R.id.widget_day_2, R.id.widget_day_3, R.id.widget_day_4, R.id.widget_day_5, R.id.widget_day_6)

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SadeWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val loaded = runCatching { EventStore(context).all() }
            val events = UpcomingAgenda.nextOccurrences(loaded.getOrDefault(emptyList()), now, limit = 6)
            val reminder = runCatching { ReminderScheduler.status(context, now) }.getOrNull()
            val urgent = reminder?.urgent
            ids.forEach { id ->
                fun createViews(tight: Boolean): RemoteViews {
                    if (urgent != null) {
                        val views = RemoteViews(context.packageName,
                            if (tight) R.layout.widget_urgent_tight else R.layout.widget_urgent)
                        views.setTextViewText(R.id.widget_urgent_title, urgent.event.title)
                        views.setContentDescription(R.id.widget_urgent_title,
                            "Yaklaşan etkinlik: ${urgent.event.title}. Henüz Farkındayım denmedi. Etkinliği aç.")
                        views.setOnClickPendingIntent(R.id.widget_root,
                            open(context, eventId = urgent.event.id, showReminder = true))
                        return views
                    }
                    val views = RemoteViews(context.packageName, if (tight) R.layout.widget_agenda_tight else R.layout.widget_agenda)
                    views.setOnClickPendingIntent(R.id.widget_root, open(context))
                    views.setOnClickPendingIntent(R.id.widget_mic, open(context, voice = true))
                    views.setOnClickPendingIntent(R.id.widget_speaker, TodayReadoutService.pendingIntent(context))
                    views.setViewVisibility(R.id.widget_rows, if (events.isEmpty()) View.GONE else View.VISIBLE)
                    views.setViewVisibility(R.id.widget_empty, if (events.isEmpty()) View.VISIBLE else View.GONE)
                    views.setTextViewText(R.id.widget_empty, if (loaded.isFailure) "Takvim için uygulamaya dokun." else context.getString(R.string.widget_empty_hint))
                    for (i in 0 until (if (tight) 3 else 6)) {
                        val occurrence = events.getOrNull(i)
                        // Preserve the three-pair grid without inventing plans in empty cells.
                        views.setViewVisibility(rows[i], if (occurrence == null) View.INVISIBLE else View.VISIBLE)
                        if (occurrence != null) {
                            val event = occurrence.event
                            val start = Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(zone)
                            val day = when (start.toLocalDate()) {
                                today -> if (occurrence.startEpochMillis <= now) "Şimdi" else "Bugün"
                                today.plusDays(1) -> "Yarın"
                                else -> start.format(DateTimeFormatter.ofPattern("dd.MM", tr))
                            }
                            views.setTextViewText(titles[i], event.title)
                            val priorityColor = when (event.priority) {
                                EventPriority.RED -> 0xFFA9322C.toInt()
                                EventPriority.ORANGE -> 0xFF9F4F16.toInt()
                                EventPriority.YELLOW -> 0xFF8A6819.toInt()
                                else -> 0xFF293029.toInt()
                            }
                            val customColor = event.colorArgb?.let { EventColors.readableAccent(it, 0xFFF5F2EA.toInt()) }
                            views.setTextColor(titles[i], customColor ?: priorityColor)
                            val timeColor = if (event.priority == EventPriority.DEFAULT) 0xFF3F5033.toInt() else priorityColor
                            views.setTextColor(times[i], customColor ?: timeColor)
                            views.setTextViewText(times[i], if (event.allDay) "Tüm gün" else start.format(DateTimeFormatter.ofPattern("HH.mm", tr)))
                            views.setTextViewTextSize(times[i], android.util.TypedValue.COMPLEX_UNIT_SP, if (event.allDay) 8.5f else 10f)
                            views.setTextViewText(days[i], day)
                            views.setContentDescription(rows[i], "${event.title}, ${start.format(DateTimeFormatter.ofPattern(if (event.allDay) "d MMMM EEEE" else "d MMMM EEEE HH.mm", tr))}${if (event.allDay) ", Tüm gün" else ""}")
                            views.setOnClickPendingIntent(rows[i], open(context, eventId = event.id))
                        }
                    }
                    return views
                }
                // A single launcher row has less height in landscape. Keep the widget
                // small and show three closest plans there instead of enlarging its host.
                val views = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    RemoteViews(mapOf(
                        SizeF(200f, 50f) to createViews(tight = true),
                        SizeF(200f, 90f) to createViews(tight = false)
                    ))
                } else {
                    val options = manager.getAppWidgetOptions(id)
                    val heightKey = if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
                        AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT
                    createViews(tight = options.getInt(heightKey, 96) < 90)
                }
                manager.updateAppWidget(id, views)
            }
            // Refresh when an event starts/ends or the date changes, with the OS's inexact timing.
            val midnight = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val boundary = (events.flatMap { listOf(it.startEpochMillis, it.endEpochMillis) } +
                listOfNotNull(reminder?.nextBoundaryEpochMillis))
                .filter { it > now }.minOrNull()?.coerceAtMost(midnight) ?: midnight
            context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
                AlarmManager.RTC, boundary + 1_000, refreshIntent(context)
            )
        }

        private fun open(context: Context, voice: Boolean = false, eventId: String? = null, showReminder: Boolean = false): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = if (voice) "dev.sade.app.VOICE" else Intent.ACTION_VIEW
                data = Uri.Builder().scheme("sade").authority("widget")
                    .appendPath(if (voice) "voice" else eventId ?: "agenda")
                    .apply { if (showReminder) appendPath("reminder") }.build()
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                eventId?.let { putExtra("event_id", it) }
                if (showReminder) putExtra("show_reminder", true)
            }
            return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun refreshIntent(context: Context) = PendingIntent.getBroadcast(
            context, 401, Intent(context, SadeWidgetProvider::class.java).setAction(REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
