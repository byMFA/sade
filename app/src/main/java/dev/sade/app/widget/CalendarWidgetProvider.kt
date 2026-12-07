package dev.sade.app.widget

import dev.sade.core.EventPriority

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import dev.sade.app.MainActivity
import dev.sade.app.R
import dev.sade.app.data.EventStore
import dev.sade.core.CalendarWidgetModel
import dev.sade.core.MonthBoardDay
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Separate providers keep existing compact/urgent widgets completely unchanged. */
class MonthCalendarWidgetProvider : CalendarWidgetProvider(true)
class WeekCalendarWidgetProvider : CalendarWidgetProvider(false)

abstract class CalendarWidgetProvider(private val monthly: Boolean) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = CalendarWidgets.updateAll(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = CalendarWidgets.updateAll(context)
    override fun onDeleted(context: Context, ids: IntArray) {
        val edit = CalendarWidgets.preferences(context).edit()
        ids.forEach { edit.remove("month_$it"); edit.remove("week_$it"); edit.remove("focus_$it") }
        edit.apply()
    }
    override fun onDisabled(context: Context) = CalendarWidgets.updateAll(context)
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == CalendarWidgets.REFRESH) { CalendarWidgets.updateAll(context); return }
        if (intent.action !in setOf(CalendarWidgets.PREVIOUS, CalendarWidgets.NEXT, CalendarWidgets.TODAY, CalendarWidgets.SELECT_DAY, CalendarWidgets.CLEAR_DAY)) return
        if (monthly && intent.action in setOf(CalendarWidgets.SELECT_DAY, CalendarWidgets.CLEAR_DAY)) return
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
        val manager = AppWidgetManager.getInstance(context)
        if (id !in manager.getAppWidgetIds(ComponentName(context, javaClass))) return
        val today = LocalDate.now()
        val prefs = CalendarWidgets.preferences(context)
        val edit = prefs.edit()
        if (!monthly) edit.remove("focus_$id")
        if (intent.action == CalendarWidgets.SELECT_DAY) {
            val day = intent.getStringExtra(CalendarWidgets.EXTRA_DAY)?.takeIf { it.length == 10 }
                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val anchor = runCatching { LocalDate.parse(prefs.getString("week_$id", "")) }.getOrDefault(today)
            val first = anchor.minusDays((anchor.dayOfWeek.value - 1).toLong())
            if (day != null && day >= first && day < first.plusDays(7) && prefs.getString("focus_$id", "") != day.toString()) {
                edit.putString("focus_$id", day.toString())
            }
        } else if (intent.action == CalendarWidgets.CLEAR_DAY) {
            // The entire focused card restores the week; it never launches an activity.
        } else if (intent.action == CalendarWidgets.TODAY) {
            edit.remove("month_$id").remove("week_$id")
        } else {
            val delta = if (intent.action == CalendarWidgets.NEXT) 1L else -1L
            if (monthly) {
                val month = runCatching { YearMonth.parse(prefs.getString("month_$id", "")) }.getOrDefault(YearMonth.from(today))
                edit.putString("month_$id", month.plusMonths(delta).toString())
            } else {
                val week = runCatching { LocalDate.parse(prefs.getString("week_$id", "")) }.getOrDefault(today)
                edit.putString("week_$id", week.plusWeeks(delta).toString())
            }
        }
        edit.apply()
        CalendarWidgets.updateAll(context)
    }
}

object CalendarWidgets {
    internal const val REFRESH = "dev.sade.app.calendar-widget.REFRESH"
    internal const val PREVIOUS = "dev.sade.app.calendar-widget.PREVIOUS"
    internal const val NEXT = "dev.sade.app.calendar-widget.NEXT"
    internal const val TODAY = "dev.sade.app.calendar-widget.TODAY"
    internal const val SELECT_DAY = "dev.sade.app.calendar-widget.SELECT_DAY"
    internal const val CLEAR_DAY = "dev.sade.app.calendar-widget.CLEAR_DAY"
    internal const val EXTRA_DAY = "calendar_widget_day"
    private val tr = Locale.forLanguageTag("tr-TR")
    private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", tr)
    private val shortDate = DateTimeFormatter.ofPattern("d MMM", tr)
    private val fullDate = DateTimeFormatter.ofPattern("d MMMM yyyy EEEE", tr)
    private val timeFormat = DateTimeFormatter.ofPattern("HH.mm", tr)
    private val dark = Color.rgb(41, 45, 39)
    private val muted = Color.rgb(127, 131, 121)
    private val weekend = Color.rgb(192, 80, 83)
    private val titles = intArrayOf(R.id.calendar_event_1, R.id.calendar_event_2, R.id.calendar_event_3)
    internal fun preferences(context: Context) = context.getSharedPreferences("sade_calendar_widgets", Context.MODE_PRIVATE)

    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val monthIds = manager.getAppWidgetIds(ComponentName(context, MonthCalendarWidgetProvider::class.java))
        val weekIds = manager.getAppWidgetIds(ComponentName(context, WeekCalendarWidgetProvider::class.java))
        val refresh = refreshIntent(context)
        if (monthIds.isEmpty() && weekIds.isEmpty()) {
            context.getSystemService(AlarmManager::class.java).cancel(refresh)
            return
        }
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val loaded = runCatching { EventStore(context).all() }
        monthIds.forEach { id ->
            val month = runCatching { YearMonth.parse(preferences(context).getString("month_$id", "")) }.getOrDefault(YearMonth.from(today))
            val days = CalendarWidgetModel.month(month, loaded.getOrDefault(emptyList()), zone)
            val options = manager.getAppWidgetOptions(id)
            val views = if (Build.VERSION.SDK_INT >= 31) RemoteViews(mapOf(
                SizeF(250f, 200f) to render(context, id, true, true, month, days, today, zone, 200, loaded.isFailure),
                SizeF(250f, 320f) to render(context, id, true, false, month, days, today, zone, 320, loaded.isFailure),
                SizeF(250f, 450f) to render(context, id, true, false, month, days, today, zone, 450, loaded.isFailure),
                SizeF(250f, 600f) to render(context, id, true, false, month, days, today, zone, 600, loaded.isFailure)
            )) else height(context, options, 420).let { availableHeight ->
                render(context, id, true, availableHeight < 320, month, days, today, zone, availableHeight, loaded.isFailure)
            }
            manager.updateAppWidget(id, views)
        }
        weekIds.forEach { id ->
            val selected = runCatching { LocalDate.parse(preferences(context).getString("week_$id", "")) }.getOrDefault(today)
            val days = CalendarWidgetModel.week(selected, loaded.getOrDefault(emptyList()), zone)
            val options = manager.getAppWidgetOptions(id)
            val views = if (Build.VERSION.SDK_INT >= 31) RemoteViews(mapOf(
                SizeF(200f, 50f) to render(context, id, false, true, YearMonth.from(selected), days, today, zone, 50, loaded.isFailure),
                SizeF(200f, 90f) to render(context, id, false, false, YearMonth.from(selected), days, today, zone, 96, loaded.isFailure)
            )) else render(context, id, false, height(context, options, 96) < 90, YearMonth.from(selected), days, today, zone, height(context, options, 96), loaded.isFailure)
            manager.updateAppWidget(id, views)
        }
        val midnight = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC, midnight + 1_000, refresh)
    }

    private fun height(context: Context, options: Bundle, fallback: Int): Int = options.getInt(
        if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, fallback)

    private fun render(context: Context, id: Int, monthly: Boolean, tight: Boolean, month: YearMonth,
                       days: List<MonthBoardDay>, today: LocalDate, zone: ZoneId, height: Int, failed: Boolean): RemoteViews {
        val views = RemoteViews(context.packageName, if (monthly) R.layout.calendar_widget_month else R.layout.calendar_widget_week)
        views.setViewVisibility(R.id.calendar_header, if (tight) View.GONE else View.VISIBLE)
        views.setTextViewText(R.id.calendar_period, if (monthly) month.atDay(1).format(monthFormat).replaceFirstChar { it.titlecase(tr) }
            else "${days.first().date.format(shortDate)}–${days.last().date.format(shortDate)}")
        views.setTextViewText(R.id.calendar_today, today.dayOfMonth.toString())
        views.setOnClickPendingIntent(R.id.calendar_previous, navigate(context, id, monthly, PREVIOUS))
        views.setOnClickPendingIntent(R.id.calendar_next, navigate(context, id, monthly, NEXT))
        views.setOnClickPendingIntent(R.id.calendar_today, navigate(context, id, monthly, TODAY))
        val selectedDay = if (days.any { it.date == today } && (!monthly || YearMonth.from(today) == month)) today else if (monthly) month.atDay(1) else days.first().date
        if (monthly) {
            views.setOnClickPendingIntent(R.id.calendar_add, open(context, id, selectedDay, add = true))
            views.setOnClickPendingIntent(R.id.calendar_widget_root, open(context, id, selectedDay))
        } else {
            views.setViewVisibility(R.id.calendar_add, View.GONE)
            views.setOnClickPendingIntent(R.id.calendar_widget_root, weekAction(context, id, CLEAR_DAY))
        }
        views.setViewVisibility(R.id.calendar_error, if (failed) View.VISIBLE else View.GONE)
        views.removeAllViews(R.id.calendar_rows)
        val focused = if (monthly) null else preferences(context).getString("focus_$id", "")
            ?.let { value -> days.firstOrNull { it.date.toString() == value } }
        if (focused != null) {
            views.setTextViewText(R.id.calendar_period, focused.date.format(shortDate))
            views.addView(R.id.calendar_rows, focusedDay(context, id, focused, zone, height, tight))
            return views
        }
        days.chunked(7).forEach { week ->
            val row = RemoteViews(context.packageName, R.layout.calendar_widget_row)
            val rowHeight = if (monthly) ((height - if (tight) 28 else 68) / (days.size / 7)).coerceAtLeast(22) else if (tight) height - 6 else height - 26
            week.forEach { day -> row.addView(R.id.calendar_week_cells, cell(context, id, monthly, tight, month, day, today, zone, rowHeight)) }
            views.addView(R.id.calendar_rows, row)
        }
        return views
    }

    private fun cell(context: Context, id: Int, monthly: Boolean, tight: Boolean, month: YearMonth,
                     day: MonthBoardDay, today: LocalDate, zone: ZoneId, rowHeight: Int): RemoteViews {
        val views = RemoteViews(context.packageName, when {
            monthly && tight -> R.layout.calendar_widget_month_cell_compact
            monthly -> R.layout.calendar_widget_month_cell
            else -> R.layout.calendar_widget_week_cell
        })
        val inside = !monthly || YearMonth.from(day.date) == month
        val isToday = day.date == today
        val weekendDay = day.date.dayOfWeek.value >= 6
        views.setTextViewText(R.id.calendar_number, day.date.dayOfMonth.toString())
        views.setTextColor(R.id.calendar_number, when { isToday -> Color.WHITE; !inside -> Color.LTGRAY; weekendDay -> weekend; else -> dark })
        views.setInt(R.id.calendar_number, "setBackgroundResource", if (isToday) R.drawable.calendar_widget_today_number else R.drawable.calendar_widget_transparent)
        views.setInt(R.id.calendar_cell_root, "setBackgroundResource", if (isToday) R.drawable.calendar_widget_today_cell else R.drawable.calendar_widget_transparent)
        if (!monthly) {
            views.setTextViewText(R.id.calendar_weekday, listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")[day.date.dayOfWeek.value - 1])
            views.setTextColor(R.id.calendar_weekday, if (weekendDay) weekend else muted)
        }
        val lines = if (tight || (monthly && rowHeight < 54)) 1 else 2
        val capacity = if (!monthly || tight) 1 else ((rowHeight - 28) / (if (lines == 2) 25 else 13)).coerceIn(1, 3)
        titles.forEachIndexed { index, titleId ->
            val occurrence = day.occurrences.getOrNull(index)?.takeIf { index < capacity }
            views.setViewVisibility(titleId, if (occurrence == null) View.GONE else View.VISIBLE)
            if (occurrence != null) {
                views.setTextViewText(titleId, occurrence.event.title)
                views.setInt(titleId, "setMaxLines", lines)
                views.setTextViewTextSize(titleId, TypedValue.COMPLEX_UNIT_SP, if (tight) 9f else if (monthly) 10f else 9.5f)
                views.setInt(titleId, "setBackgroundResource", if (!inside) R.drawable.calendar_widget_event_muted
                    else when (occurrence.event.priority) {
                        EventPriority.RED -> R.drawable.calendar_widget_event_red
                        EventPriority.ORANGE -> R.drawable.calendar_widget_event_orange
                        EventPriority.YELLOW -> R.drawable.calendar_widget_event_yellow
                        else -> if (occurrence.event.showsWeeklyRepeat) R.drawable.calendar_widget_event_weekly else R.drawable.calendar_widget_event_single
                    })
            }
        }
        val remaining = (day.occurrences.size - capacity).coerceAtLeast(0)
        views.setViewVisibility(R.id.calendar_more, if (remaining > 0 && !tight) View.VISIBLE else View.GONE)
        views.setTextViewText(R.id.calendar_more, "+$remaining")
        views.setOnClickPendingIntent(R.id.calendar_cell_root,
            if (monthly) open(context, id, day.date) else weekAction(context, id, SELECT_DAY, day.date))
        // Keep RemoteViews parcels bounded for imported days with many long records.
        // The day itself opens the full list; visible titles retain their complete labels.
        val complete = day.occurrences.take(3).joinToString("; ") { "${it.event.title}, ${Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).format(timeFormat)}" }
        views.setContentDescription(R.id.calendar_cell_root, "${day.date.format(fullDate)}, ${day.occurrences.size} etkinlik${if (complete.isEmpty()) "" else ": $complete"}")
        return views
    }

    private fun focusedDay(context: Context, id: Int, day: MonthBoardDay, zone: ZoneId, height: Int, tight: Boolean): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.calendar_widget_week_focus)
        val available = (height - if (tight) 6 else 28).coerceAtLeast(25)
        val capacity = ((available - 17) / 18).coerceIn(1, 3)
        val count = capacity
        views.setTextViewText(R.id.calendar_focus_heading,
            day.date.format(DateTimeFormatter.ofPattern("d MMMM · EEEE", tr)))
        val visible = day.occurrences.take(count)
        val ids = intArrayOf(R.id.calendar_focus_event_1, R.id.calendar_focus_event_2, R.id.calendar_focus_event_3)
        ids.forEachIndexed { index, viewId ->
            val occurrence = visible.getOrNull(index)
            views.setViewVisibility(viewId, if (occurrence != null) View.VISIBLE else View.GONE)
            if (occurrence != null) {
                val time = if (occurrence.event.allDay) "Tüm gün" else Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(zone).format(timeFormat)
                views.setTextViewText(viewId, "$time  ${occurrence.event.title}")
                views.setInt(viewId, "setMaxLines", if (!tight && day.occurrences.size == 1 && available >= 50) 2 else 1)
                views.setTextViewTextSize(viewId, TypedValue.COMPLEX_UNIT_SP, if (tight) 11f else 13f)
                views.setInt(viewId, "setBackgroundResource", when (occurrence.event.priority) {
                    EventPriority.RED -> R.drawable.calendar_widget_event_red
                    EventPriority.ORANGE -> R.drawable.calendar_widget_event_orange
                    EventPriority.YELLOW -> R.drawable.calendar_widget_event_yellow
                    else -> if (occurrence.event.showsWeeklyRepeat) R.drawable.calendar_widget_event_weekly else R.drawable.calendar_widget_event_single
                })
            }
        }
        val remaining = (day.occurrences.size - visible.size).coerceAtLeast(0)
        views.setViewVisibility(R.id.calendar_focus_more, if (remaining > 0 || day.occurrences.isEmpty()) View.VISIBLE else View.GONE)
        views.setTextViewText(R.id.calendar_focus_more, if (day.occurrences.isEmpty()) "Bu gün için plan yok." else "+$remaining etkinlik")
        views.setTextViewTextSize(R.id.calendar_focus_heading, TypedValue.COMPLEX_UNIT_SP, if (tight) 11f else 13f)
        views.setOnClickPendingIntent(R.id.calendar_focus_root, weekAction(context, id, CLEAR_DAY))
        val description = day.occurrences.take(5).joinToString("; ") {
            "${Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).format(timeFormat)}, ${it.event.title}"
        }
        views.setContentDescription(R.id.calendar_focus_root,
            "${day.date.format(fullDate)}, ${day.occurrences.size} etkinlik. $description. Haftaya dönmek için dokun.")
        return views
    }

    private fun weekAction(context: Context, id: Int, action: String, day: LocalDate? = null): PendingIntent {
        val intent = Intent(context, WeekCalendarWidgetProvider::class.java).setAction(action)
            .setData(Uri.parse("sade://calendar-widget/$id/$action/${day ?: "week"}"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        day?.let { intent.putExtra(EXTRA_DAY, it.toString()) }
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun navigate(context: Context, id: Int, monthly: Boolean, action: String): PendingIntent {
        val component = if (monthly) MonthCalendarWidgetProvider::class.java else WeekCalendarWidgetProvider::class.java
        val intent = Intent(context, component).setAction(action)
            .setData(Uri.parse("sade://calendar-widget/$id/$action"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun open(context: Context, id: Int, day: LocalDate, add: Boolean = false): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("sade://calendar-widget/$id/${if (add) "add" else "day"}/$day")
            putExtra("calendar_day", day.toString()); putExtra("show_month_board", true)
            if (add) putExtra("add_event_on_day", day.toString())
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun refreshIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(context, 710,
        Intent(context, MonthCalendarWidgetProvider::class.java).setAction(REFRESH).setData(Uri.parse("sade://calendar-widget/refresh")),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}
