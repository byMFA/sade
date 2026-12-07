package dev.sade.app.prayer

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import androidx.core.content.ContextCompat
import dev.sade.app.MainActivity
import dev.sade.app.R
import dev.sade.app.widget.PrayerWidgetProvider
import dev.sade.core.Prayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** A daily network job and short cache-only prayer boundaries; no always-running service. */
object PrayerUpdates {
    const val CHANNEL = "sade_prayer_times_v1"
    const val NOTIFICATION_ID = 9381
    const val JOB_ID = 9382
    const val EXTRA_OPEN_PRAYERS = "show_prayer_times"
    internal const val BOUNDARY_ACTION = "dev.sade.app.PRAYER_BOUNDARY"
    private const val ENABLED = "lockscreen_enabled"
    private const val RETRY_MILLIS = 30 * 60_000L
    private val gate = Any()
    private var generation = 0L
    private var lastDataFingerprint: String? = null
    private var lastNotificationFingerprint: String? = null
    private val changes = MutableStateFlow(0L)
    val revision: StateFlow<Long> = changes
    internal val cacheWorker: ExecutorService = Executors.newSingleThreadExecutor()
    internal val networkWorker: ExecutorService = Executors.newSingleThreadExecutor()
    private val clock = DateTimeFormatter.ofPattern("HH.mm", Locale.forLanguageTag("tr-TR"))
    private val dayFormat = DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("tr-TR"))

    private fun settings(context: Context) = context.applicationContext.getSharedPreferences("sade_prayer_settings_v1", Context.MODE_PRIVATE)
    fun isLockScreenEnabled(context: Context): Boolean = settings(context).getBoolean(ENABLED, true)

    fun setLockScreenEnabled(context: Context, enabled: Boolean) {
        synchronized(gate) {
            check(settings(context).edit().putBoolean(ENABLED, enabled).commit()) { "Bildirim ayarı kaydedilemedi." }
            generation++
            lastNotificationFingerprint = null
            if (!enabled) {
                context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
                context.getSystemService(AlarmManager::class.java).cancel(boundaryIntent(context))
            }
        }
        ensureScheduled(context)
    }

    fun onLocationChanged(context: Context) {
        synchronized(gate) {
            generation++
            lastDataFingerprint = null; lastNotificationFingerprint = null
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            context.getSystemService(AlarmManager::class.java).cancel(boundaryIntent(context))
            context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
        }
        ensureScheduled(context)
    }

    /** Safe on the UI thread. Cached reading and all network work run on separate workers. */
    fun ensureScheduled(context: Context, onComplete: (() -> Unit)? = null) {
        val app = context.applicationContext
        createChannel(app)
        val token = synchronized(gate) { generation }
        cacheWorker.execute {
            try { runCatching { updateFromCache(app, token, scheduleNetwork = true) } }
            finally { onComplete?.invoke() }
        }
    }

    fun refreshAsync(context: Context, forceNetwork: Boolean = false) {
        if (!forceNetwork) { ensureScheduled(context); return }
        val app = context.applicationContext
        val token = synchronized(gate) { generation }
        networkWorker.execute {
            val city = PrayerRepository(app).selectedCity() ?: return@execute
            runCatching { PrayerRepository(app).getDay(city, today(), forceRefresh = true) }
            if (isCurrent(app, token, city.id)) updateFromCache(app, token, scheduleNetwork = true)
        }
    }

    fun notificationsAllowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun notificationSettingsIntent(context: Context): Intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    private fun today(now: Long = System.currentTimeMillis()) = Instant.ofEpochMilli(now).atZone(PrayerZone).toLocalDate()
    private fun fetchedToday(day: PrayerDay?, now: Long): Boolean =
        day != null && !PrayerRefreshPolicy.needsRefresh(day.fetchedAt, now)
    private fun isCurrent(context: Context, token: Long, locationId: Int): Boolean = synchronized(gate) {
        generation == token && PrayerRepository(context).selectedCity()?.id == locationId
    }

    /** Never performs HTTP or waits for the repository's network lock. */
    internal fun updateFromCache(context: Context, token: Long? = null, scheduleNetwork: Boolean = true) {
        createChannel(context)
        val ownGeneration = token ?: synchronized(gate) { generation }
        val repository = PrayerRepository(context)
        val city = repository.selectedCity()
        if (city == null) {
            synchronized(gate) {
                if (generation != ownGeneration || repository.selectedCity() != null) return
                context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
                context.getSystemService(AlarmManager::class.java).cancel(boundaryIntent(context))
                context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
                lastDataFingerprint = null; lastNotificationFingerprint = null
                PrayerWidgetProvider.render(context, null, null, System.currentTimeMillis())
            }
            return
        }
        val now = System.currentTimeMillis()
        val date = today(now)
        val day = repository.cachedDay(city, date)
        val adjacent = listOf(date.minusDays(1), date.plusDays(1)).mapNotNull { repository.cachedDay(city, it) }
        val days = (listOfNotNull(day) + adjacent).associate { it.date to it.times }
        val timeline = PrayerNotificationTimeline.build(days, now)
        val dataFingerprint = "${city.id}:$date:${day?.fetchedAt}:${day?.times}"
        synchronized(gate) {
            if (!isCurrent(context, ownGeneration, city.id)) return
            if (lastDataFingerprint != dataFingerprint) {
                lastDataFingerprint = dataFingerprint
                changes.value += 1
            }
            PrayerWidgetProvider.render(context, city, timeline, now)
            if (isLockScreenEnabled(context)) {
                post(context, city, day, timeline)
            } else {
                context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
                lastNotificationFingerprint = null
            }
            // A standalone widget must keep advancing even when notifications are off.
            if (isLockScreenEnabled(context) || PrayerWidgetProvider.hasWidgets(context))
                setBoundary(context, timeline.nextBoundaryEpochMillis)
            else context.getSystemService(AlarmManager::class.java).cancel(boundaryIntent(context))
            if (scheduleNetwork) scheduleNetworkJob(context, city.id,
                if (fetchedToday(day, now)) PrayerNotificationTimeline.nextDailyRefresh(now) else now + 1_000L)
        }
    }

    /** Called by the system job worker. Its completion schedules another one-shot daily job. */
    internal fun runNetworkJob(context: Context, expectedLocation: Int, stopped: () -> Boolean): Long {
        val repository = PrayerRepository(context)
        val city = repository.selectedCity() ?: return Long.MAX_VALUE
        if (city.id != expectedLocation) return System.currentTimeMillis() + 1_000L
        val token = synchronized(gate) { generation }
        val result = runCatching { repository.getDay(city, today()) }.getOrNull()
        if (stopped() || !isCurrent(context, token, city.id)) return Long.MAX_VALUE
        updateFromCache(context, token, scheduleNetwork = false)
        val now = System.currentTimeMillis()
        return if (result != null && fetchedToday(result, now) && result.date == today(now) && result.refreshError == null)
            PrayerNotificationTimeline.nextDailyRefresh(now) else now + RETRY_MILLIS
    }

    internal fun scheduleAfterJob(context: Context, expectedLocation: Int, at: Long) {
        if (at == Long.MAX_VALUE) return
        synchronized(gate) {
            PrayerRepository(context).selectedCity()?.let { city ->
                if (city.id == expectedLocation) scheduleNetworkJob(context, city.id, at, replace = true)
                else scheduleNetworkJob(context, city.id, System.currentTimeMillis() + 1_000L)
            }
        }
    }

    /** Job minimum latency is elapsed time; a wall-clock edit must recalculate it. */
    internal fun resetNetworkSchedule(context: Context) {
        synchronized(gate) { context.getSystemService(JobScheduler::class.java).cancel(JOB_ID) }
    }

    private fun scheduleNetworkJob(context: Context, locationId: Int, at: Long, replace: Boolean = false) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val previous = scheduler.getPendingJob(JOB_ID)
        if (!replace && previous != null && previous.extras.getInt("location") == locationId && previous.extras.getLong("at") <= at) return
        val extras = PersistableBundle().apply { putInt("location", locationId); putLong("at", at) }
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, PrayerUpdateJobService::class.java))
            .setPersisted(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setMinimumLatency((at - System.currentTimeMillis()).coerceAtLeast(0L))
            .setBackoffCriteria(RETRY_MILLIS, JobInfo.BACKOFF_POLICY_EXPONENTIAL).setExtras(extras).build()
        scheduler.schedule(job)
    }

    private fun boundaryIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(context, 9383,
        Intent(context, PrayerBoundaryReceiver::class.java).setAction(BOUNDARY_ACTION).setData(Uri.parse("sade://prayer/boundary")),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun setBoundary(context: Context, at: Long) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val operation = boundaryIntent(context)
        alarm.cancel(operation)
        if (Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()) {
            try { alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation); return }
            catch (_: SecurityException) { /* Revoked access falls back to the OS-managed timer. */ }
        }
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
    }

    private fun createChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Kilit ekranı namaz vakitleri", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Sıradaki namaza kalan süre ve günlük vakitler."
                setSound(null, null); enableVibration(false); setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
    }

    private fun post(context: Context, city: PrayerCity, day: PrayerDay?, timeline: PrayerNoticeTimeline) {
        if (!notificationsAllowed(context)) return
        val countdown = PrayerCountdown.from(timeline, System.currentTimeMillis())
        val headline = countdown?.let { "${it.caption} kalan" } ?: "Vakitler güncelleniyor"
        val next = countdown?.let {
            val target = Instant.ofEpochMilli(it.targetEpochMillis).atZone(PrayerZone)
            "${it.nextPrayer?.label.orEmpty()} · ${target.format(clock)}${if (target.toLocalDate() > timeline.date) " · yarın" else ""}"
        } ?: if (day == null) "İnternet geldiğinde otomatik yenilenir." else "Sonraki günün vakitleri güncelleniyor."
        val table = timeline.daily.joinToString("\n") {
            "${if (it.prayer == Prayer.SABAH) "Sabah (imsak)" else it.prayer.label}  ${it.time.format(clock)}"
        }
        val text = buildString {
            append(city.displayName).append("\n").append(next)
            if (table.isNotEmpty()) append("\n\n").append(table)
            append("\n\nDiyanet · ").append(timeline.date.format(dayFormat))
            if (city.usesProvinceTimes) append("\n").append(city.basisLabel)
        }
        val fingerprint = "${city.id}:${countdown?.targetEpochMillis}:$headline:$text"
        val manager = context.getSystemService(NotificationManager::class.java)
        if (lastNotificationFingerprint == fingerprint && manager.activeNotifications.any { it.id == NOTIFICATION_ID }) return
        val open = PendingIntent.getActivity(context, 9384,
            Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
                .setData(Uri.parse("sade://prayer/times")).putExtra(EXTRA_OPEN_PRAYERS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notice = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_sade)
            .setContentTitle(headline).setContentText(next).setSubText(city.displayName)
            .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_STATUS)
            .setWhen(countdown?.targetEpochMillis ?: System.currentTimeMillis())
            .setUsesChronometer(countdown != null).setChronometerCountDown(countdown != null)
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(countdown != null).setLocalOnly(true).build()
        runCatching { manager.notify(NOTIFICATION_ID, notice) }.onSuccess { lastNotificationFingerprint = fingerprint }
    }
}
