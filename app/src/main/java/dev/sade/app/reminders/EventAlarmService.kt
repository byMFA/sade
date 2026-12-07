package dev.sade.app.reminders

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import dev.sade.core.EventOccurrence

/** A user-requested alarm on the alarm audio stream, owned and stopped by this app. */
class EventAlarmService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var prepared = false
    private var focusGranted = false
    private var destroyed = false
    private var ownKey: String? = null
    private var ownOccurrence: EventOccurrence? = null
    private lateinit var audio: AudioManager
    private lateinit var focus: AudioFocusRequest
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val check = object : Runnable {
        override fun run() {
            if (destroyed) return
            val current = runCatching { ReminderScheduler.status(this@EventAlarmService) }.getOrNull()
            if (current?.alarm == null || current.occurrenceKey != ownKey) {
                stopSelf(); return
            }
            if (!focusGranted) requestFocus()
            startIfReady()
            handler.postDelayed(this, 5_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes).setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener({ change ->
                if (!destroyed) {
                    focusGranted = change == AudioManager.AUDIOFOCUS_GAIN
                    if (focusGranted) startIfReady()
                    else if (prepared) runCatching { player?.pause() }
                }
            }, handler).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val current = runCatching { ReminderScheduler.status(this) }.getOrNull()
        val occurrence = current?.alarm
        val key = current?.occurrenceKey
        if (occurrence == null || key == null) {
            stopSelf(startId); return START_NOT_STICKY
        }
        ReminderScheduler.createChannels(this)
        val notification = ReminderScheduler.alarmNotification(this, occurrence, key)
        if (Build.VERSION.SDK_INT >= 29) startForeground(ReminderScheduler.ALARM_NOTIFICATION_ID, notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(ReminderScheduler.ALARM_NOTIFICATION_ID, notification)
        // Audio focus on Android 15 is requested after this service is foreground.
        if (ownKey != key) {
            releasePlayer()
            ownKey = key
            ownOccurrence = occurrence
            activeOccurrenceKey = key
            ReminderScheduler.refreshAudibleClock(this)
            requestFocus()
            preparePlayer(occurrence, key)
        }
        handler.removeCallbacks(check)
        handler.postDelayed(check, 5_000L)
        return START_STICKY
    }

    private fun requestFocus() {
        focusGranted = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }
    private fun preparePlayer(occurrence: EventOccurrence, key: String) {
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        if (sound == null) { failed(occurrence, key); return }
        try {
            val media = MediaPlayer()
            player = media
            media.setAudioAttributes(attributes)
            media.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            media.setDataSource(this, sound)
            media.isLooping = true
            media.setOnPreparedListener {
                if (!destroyed && player === media) { prepared = true; startIfReady() }
            }
            media.setOnErrorListener { _, _, _ ->
                if (!destroyed && player === media && ownKey == key) failed(occurrence, key)
                true
            }
            media.prepareAsync()
        } catch (_: Exception) { failed(occurrence, key) }
    }
    private fun startIfReady() {
        if (destroyed || !prepared || !focusGranted) return
        val current = runCatching { ReminderScheduler.status(this) }.getOrNull()
        if (current?.alarm == null || current.occurrenceKey != ownKey) { stopSelf(); return }
        runCatching { if (player?.isPlaying == false) player?.start() }
            .onFailure { ownOccurrence?.let { failed(it, ownKey.orEmpty()) } }
    }
    private fun failed(occurrence: EventOccurrence, key: String) {
        if (destroyed || ownKey != key) return
        runCatching { ReminderScheduler.postAlarmFallback(this, occurrence, key) }
        stopSelf()
    }
    private fun releasePlayer() {
        prepared = false
        player?.let { runCatching { it.stop() }; runCatching { it.release() } }
        player = null
    }
    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        releasePlayer()
        audio.abandonAudioFocusRequest(focus)
        if (activeOccurrenceKey == ownKey) activeOccurrenceKey = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        @Volatile var activeOccurrenceKey: String? = null
            private set
        internal fun start(context: Context) {
            context.startForegroundService(Intent(context, EventAlarmService::class.java))
        }
        internal fun stop(context: Context) {
            context.stopService(Intent(context, EventAlarmService::class.java))
        }
    }
}
