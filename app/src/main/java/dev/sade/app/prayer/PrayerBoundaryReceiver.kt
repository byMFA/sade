package dev.sade.app.prayer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class PrayerBoundaryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(PrayerUpdates.BOUNDARY_ACTION, Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_DATE_CHANGED, Intent.ACTION_USER_PRESENT)) return
        val pending = goAsync()
        val app = context.applicationContext
        if (intent.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) PrayerUpdates.resetNetworkSchedule(app)
        PrayerUpdates.cacheWorker.execute {
            try { runCatching { PrayerUpdates.updateFromCache(app) } }
            finally { pending.finish() }
        }
    }
}
