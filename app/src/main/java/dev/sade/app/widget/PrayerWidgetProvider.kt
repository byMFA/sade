package dev.sade.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import dev.sade.app.MainActivity
import dev.sade.app.R
import dev.sade.app.prayer.PrayerCity
import dev.sade.app.prayer.PrayerCountdown
import dev.sade.app.prayer.PrayerNoticeTimeline
import dev.sade.app.prayer.PrayerUpdates
import dev.sade.app.prayer.PrayerZone
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A passive countdown widget. Supported lock-screen hosts can display the same RemoteViews. */
class PrayerWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)
    override fun onEnabled(context: Context) = refresh(context)
    override fun onDisabled(context: Context) = refresh(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        refresh(context)

    private fun refresh(context: Context) {
        val pending = goAsync()
        try { PrayerUpdates.ensureScheduled(context) { pending.finish() } }
        catch (_: Exception) { pending.finish() }
    }

    companion object {
        private val clock = DateTimeFormatter.ofPattern("HH.mm", Locale.forLanguageTag("tr-TR"))
        fun hasWidgets(context: Context): Boolean = widgetIds(context).isNotEmpty()
        private fun widgetIds(context: Context) = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, PrayerWidgetProvider::class.java))

        /** Called from the cache worker after the selected location/generation is validated. */
        fun render(context: Context, city: PrayerCity?, timeline: PrayerNoticeTimeline?, now: Long) {
            val ids = widgetIds(context)
            if (ids.isEmpty()) return
            val countdown = timeline?.let { PrayerCountdown.from(it, now) }
            val open = PendingIntent.getActivity(context, 9385,
                Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
                    .setData(Uri.parse("sade://prayer/widget"))
                    .putExtra(PrayerUpdates.EXTRA_OPEN_PRAYERS, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            fun views(compact: Boolean): RemoteViews = RemoteViews(context.packageName, R.layout.widget_prayer).apply {
                setOnClickPendingIntent(R.id.prayer_widget_root, open)
                setTextViewText(R.id.prayer_widget_caption, countdown?.caption ?: if (city == null) "İl ve ilçe seç" else "Vakitler yenileniyor")
                setTextViewTextSize(R.id.prayer_widget_caption, android.util.TypedValue.COMPLEX_UNIT_SP, if (compact) 11f else 12f)
                setViewVisibility(R.id.prayer_widget_counter, if (countdown == null) View.GONE else View.VISIBLE)
                setViewVisibility(R.id.prayer_widget_empty, if (countdown == null) View.VISIBLE else View.GONE)
                setTextViewText(R.id.prayer_widget_empty, if (city == null) "Namaz vakitlerini aç" else "Bağlantı bekleniyor")
                setViewVisibility(R.id.prayer_widget_place, if (compact) View.GONE else View.VISIBLE)
                val targetClock = countdown?.let { Instant.ofEpochMilli(it.targetEpochMillis).atZone(PrayerZone).format(clock) }
                setTextViewText(R.id.prayer_widget_place, listOfNotNull(city?.displayName, targetClock).joinToString(" · "))
                // The host ticks this natively; no foreground service or per-second app wake-ups.
                setChronometerCountDown(R.id.prayer_widget_counter, true)
                setChronometer(R.id.prayer_widget_counter,
                    SystemClock.elapsedRealtime() + ((countdown?.targetEpochMillis ?: now) - now), null, countdown != null)
                setTextViewTextSize(R.id.prayer_widget_counter, android.util.TypedValue.COMPLEX_UNIT_SP, if (compact) 22f else 26f)
            }
            val manager = AppWidgetManager.getInstance(context)
            ids.forEach { id ->
                val content = if (Build.VERSION.SDK_INT >= 31) RemoteViews(mapOf(
                    SizeF(96f, 56f) to views(true), SizeF(132f, 76f) to views(false)))
                else views(manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 76) < 72)
                manager.updateAppWidget(id, content)
            }
        }
    }
}
