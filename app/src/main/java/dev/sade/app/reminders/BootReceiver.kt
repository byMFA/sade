package dev.sade.app.reminders

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.sade.app.widget.SadeWidgetProvider
import dev.sade.app.widget.CalendarWidgets
import dev.sade.app.data.EventStore
import dev.sade.app.wear.WearSync
import dev.sade.app.google.GoogleCalendarSync

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) return
        runCatching { GoogleCalendarSync.schedule(context); GoogleCalendarSync.refreshAsync(context) }
        runCatching { ReminderScheduler.rescheduleAll(context) }
        runCatching { SadeWidgetProvider.updateAll(context) }
        runCatching { CalendarWidgets.updateAll(context) }
        runCatching { WearSync.publish(context, EventStore(context).all()) }
    }
}
