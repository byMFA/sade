package dev.sade.app.google

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import java.io.Closeable
import java.util.concurrent.Executors

/** Device-calendar changes are local; no Gmail access, cloud credentials or large SDK are needed. */
object GoogleCalendarSync {
    internal const val PERIODIC_JOB = 7351
    internal const val CONTENT_JOB = 7352
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val lock = Any()
    private var observer: ContentObserver? = null
    private var observedContext: Context? = null
    private var scheduledRefresh: Runnable? = null

    fun observe(context: Context): Closeable {
        schedule(context)
        return Closeable { stopObserving() }
    }

    fun schedule(context: Context) {
        val app = context.applicationContext
        if (!GoogleCalendarRepository.hasPermission(app) || GoogleCalendarRepository.status(app).accountName == null) {
            cancel(app)
            return
        }
        val scheduler = app.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(PERIODIC_JOB) == null) {
            scheduler.schedule(JobInfo.Builder(PERIODIC_JOB, ComponentName(app, GoogleCalendarJobService::class.java))
                .setPeriodic(15 * 60_000L).setPersisted(true).build())
        }
        if (scheduler.getPendingJob(CONTENT_JOB) == null) armContentJob(app)
        synchronized(lock) {
            if (observer == null) {
                val change = object : ContentObserver(handler) {
                    override fun onChange(selfChange: Boolean) {
                        synchronized(lock) {
                            scheduledRefresh?.let(handler::removeCallbacks)
                            scheduledRefresh = Runnable { refreshAsync(app) }.also { handler.postDelayed(it, 750L) }
                        }
                    }
                }
                runCatching {
                    app.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, change)
                }.onSuccess { observer = change; observedContext = app }
            }
        }
    }

    fun refreshAsync(context: Context) {
        val app = context.applicationContext
        worker.execute { runCatching { GoogleCalendarRepository.refresh(app) } }
    }

    fun cancel(context: Context) {
        val scheduler = context.applicationContext.getSystemService(JobScheduler::class.java)
        scheduler.cancel(PERIODIC_JOB)
        scheduler.cancel(CONTENT_JOB)
        stopObserving()
    }

    private fun stopObserving() = synchronized(lock) {
        scheduledRefresh?.let(handler::removeCallbacks)
        scheduledRefresh = null
        observer?.let { change -> observedContext?.let { app ->
            runCatching { app.contentResolver.unregisterContentObserver(change) }
        } }
        observer = null; observedContext = null
    }

    internal fun armContentJob(context: Context) {
        if (!GoogleCalendarRepository.hasPermission(context) || GoogleCalendarRepository.status(context).accountName == null) return
        context.getSystemService(JobScheduler::class.java).schedule(
            JobInfo.Builder(CONTENT_JOB, ComponentName(context, GoogleCalendarJobService::class.java))
                .addTriggerContentUri(JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI,
                    JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(2_000L).setTriggerContentMaxDelay(10_000L).build())
    }
}

/** The provider trigger is re-armed after each delivery; the persisted job also rolls the date window. */
class GoogleCalendarJobService : JobService() {
    private val worker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var destroyed = false
    private var replacingContentRun: JobParameters? = null

    override fun onStartJob(params: JobParameters): Boolean {
        worker.execute {
            runCatching { GoogleCalendarRepository.refresh(applicationContext) }
            handler.post {
                if (!destroyed) {
                    if (params.jobId == GoogleCalendarSync.CONTENT_JOB) {
                        // Android's documented content-trigger pattern replaces this same job
                        // instead of finishing it, preserving changes arriving during refresh.
                        replacingContentRun = params
                        GoogleCalendarSync.armContentJob(applicationContext)
                    }
                    else jobFinished(params, false)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        if (replacingContentRun?.jobId == params.jobId) {
            replacingContentRun = null
            return false
        }
        return GoogleCalendarRepository.hasPermission(this) && GoogleCalendarRepository.status(this).accountName != null
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        super.onDestroy()
    }
}
