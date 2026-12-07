package dev.sade.wear

import android.content.Intent
import dev.sade.wear.reminders.WatchReminders
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService

class WatchDataService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val repository = WatchRepository(this)
        var changed = false
        for (event in events) {
            if (event.type == DataEvent.TYPE_CHANGED && repository.consume(event.dataItem)) changed = true
        }
        if (changed) sendBroadcast(Intent(ACTION_REFRESH).setPackage(packageName))
    }

    override fun onPeerConnected(peer: Node) {
        WatchReminders.retryAcknowledgements(this)
        WatchReminders.reschedule(this)
    }

    companion object { const val ACTION_REFRESH = "dev.sade.wear.REFRESH" }
}
