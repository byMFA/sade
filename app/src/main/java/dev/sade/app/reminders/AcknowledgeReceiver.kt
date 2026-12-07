package dev.sade.app.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Immutable, app-owned notification actions acknowledge only their exact current occurrence. */
class AcknowledgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderScheduler.ACTION_ACKNOWLEDGE) return
        val key = intent.getStringExtra(ReminderScheduler.EXTRA_KEY) ?: return
        runCatching { ReminderScheduler.acknowledge(context, key) }
    }
}
