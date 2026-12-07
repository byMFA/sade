package dev.sade.wear.reminders

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.concurrent.Executors

class WatchReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WatchReminders.TICK) return
        val result = goAsync()
        worker.execute { try { runCatching { WatchReminders.tick(context.applicationContext) } } finally { result.finish() } }
    }
    companion object { private val worker = Executors.newSingleThreadExecutor() }
}
class WatchAcknowledgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WatchReminders.ACKNOWLEDGE) return
        val key = intent.getStringExtra(WatchReminders.EXTRA_KEY) ?: return
        val result = goAsync()
        worker.execute { try { runCatching { WatchReminders.acknowledge(context.applicationContext, key) } } finally { result.finish() } }
    }
    companion object { private val worker = Executors.newSingleThreadExecutor() }
}
class WatchReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) return
        val result = goAsync()
        worker.execute { try {
            runCatching { WatchReminders.reschedule(context.applicationContext) }
            runCatching { WatchReminders.retryAcknowledgements(context.applicationContext) }
        } finally { result.finish() } }
    }
    companion object { private val worker = Executors.newSingleThreadExecutor() }
}
