package dev.sade.app.prayer

import android.app.job.JobParameters
import android.app.job.JobService
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class PrayerUpdateJobService : JobService() {
    private val running = ConcurrentHashMap<JobParameters, AtomicBoolean>()
    private val main = Handler(Looper.getMainLooper())

    override fun onStartJob(params: JobParameters): Boolean {
        val stopped = AtomicBoolean(false)
        running[params] = stopped
        PrayerUpdates.networkWorker.execute {
            val next = runCatching { PrayerUpdates.runNetworkJob(applicationContext, params.extras.getInt("location"), stopped::get) }
                .getOrElse { System.currentTimeMillis() + 30 * 60_000L }
            main.post {
                if (running.remove(params) === stopped && !stopped.get()) {
                    // Finish the old instance before scheduling the same persisted job ID again.
                    jobFinished(params, false)
                    PrayerUpdates.scheduleAfterJob(applicationContext, params.extras.getInt("location"), next)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params)?.set(true)
        return true
    }
}
