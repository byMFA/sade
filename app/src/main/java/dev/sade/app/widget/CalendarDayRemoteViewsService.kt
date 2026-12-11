package dev.sade.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import dev.sade.app.R
import dev.sade.app.data.EventStore
import dev.sade.core.CalendarWidgetModel
import dev.sade.core.EventOccurrence
import dev.sade.core.EventPriority
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Legacy Android collection adapter, also used for days too large for an inline parcel. */
class CalendarDayRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = DayFactory(applicationContext, intent)

    private class DayFactory(private val context: Context, intent: Intent) : RemoteViewsFactory {
        private val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
        private val date = intent.getStringExtra(CalendarWidgets.EXTRA_DAY)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        private val tight = intent.getBooleanExtra("tight", false)
        @Volatile private var rows: List<EventOccurrence> = emptyList()
        override fun onCreate() = Unit
        override fun onDestroy() { rows = emptyList() }
        override fun onDataSetChanged() {
            rows = runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val owned = manager.getAppWidgetIds(ComponentName(context, WeekCalendarWidgetProvider::class.java))
                if (widgetId !in owned || date == null ||
                    CalendarWidgets.preferences(context).getString("focus_$widgetId", "") != date.toString()) emptyList()
                else CalendarWidgetModel.week(date, EventStore(context).all(), ZoneId.systemDefault())
                    .single { it.date == date }.occurrences
            }.getOrDefault(emptyList())
        }
        override fun getCount() = rows.size
        override fun getViewAt(position: Int): RemoteViews? = rows.getOrNull(position)?.let {
            CalendarWidgetDayRows.view(context, it, tight, ZoneId.systemDefault())
        }
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 2
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false
    }
}

internal object CalendarWidgetDayRows {
    private val timeFormat = DateTimeFormatter.ofPattern("HH.mm", Locale.forLanguageTag("tr-TR"))
    fun background(occurrence: EventOccurrence) = when (occurrence.event.priority) {
        EventPriority.RED -> R.drawable.calendar_widget_event_red
        EventPriority.ORANGE -> R.drawable.calendar_widget_event_orange
        EventPriority.YELLOW -> R.drawable.calendar_widget_event_yellow
        else -> if (occurrence.event.showsWeeklyRepeat) R.drawable.calendar_widget_event_weekly else R.drawable.calendar_widget_event_single
    }

    fun view(context: Context, occurrence: EventOccurrence, tight: Boolean, zone: ZoneId): RemoteViews {
        val views = RemoteViews(context.packageName,
            if (tight) R.layout.calendar_widget_day_event_tight else R.layout.calendar_widget_day_event)
        val time = if (occurrence.event.allDay) "Tüm gün" else Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(zone).format(timeFormat)
        // Full labels wrap; the ListView can scroll through every record in the day.
        views.setTextViewText(R.id.calendar_day_event_text, "$time  ${occurrence.event.title}")
        views.setInt(R.id.calendar_day_event_text, "setBackgroundResource", background(occurrence))
        return views
    }
}
