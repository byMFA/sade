package dev.sade.app.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** No event payload is trusted: every alarm delivery recalculates the current saved schedule. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(ReminderScheduler.ACTION_TICK, ReminderScheduler.ACTION_REMIND)) return
        runCatching { ReminderScheduler.tick(context) }
            .onFailure { runCatching { ReminderScheduler.rescheduleAll(context) } }
    }
}
