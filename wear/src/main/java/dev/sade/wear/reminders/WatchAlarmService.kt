package dev.sade.wear.reminders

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
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dev.sade.wear.WatchTodayReadoutService

/** Finite ownership by one current occurrence; sound/vibration stop on either device's acknowledgment. */
class WatchAlarmService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var prepared = false
    private var granted = false
    private var destroyed = false
    private var ownKey: String? = null
    private lateinit var audio: AudioManager
    private lateinit var focus: AudioFocusRequest
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val check = object : Runnable {
        override fun run() {
            if (destroyed) return
            val state = WatchReminders.status(this@WatchAlarmService)
            if (state.alarm == null || state.occurrenceKey != ownKey) {
                stopSelf()
                WatchReminders.reschedule(this@WatchAlarmService)
                return
            }
            if (!granted) granted = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            playIfReady()
            handler.postDelayed(this, 5_000L)
        }
    }
    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(true).setOnAudioFocusChangeListener({ change ->
                if (!destroyed) {
                    granted = change == AudioManager.AUDIOFOCUS_GAIN
                    if (granted) playIfReady() else if (prepared) runCatching { player?.pause() }
                }
            }, handler).build()
        vibrator = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java).defaultVibrator
            else @Suppress("DEPRECATION") (getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val state = WatchReminders.status(this)
        val item = state.alarm
        val key = state.occurrenceKey
        if (item == null || key == null) { stopSelf(startId); return START_NOT_STICKY }
        WatchReminders.createChannels(this)
        startForeground(WatchReminders.ALARM_ID, WatchReminders.alarmNotification(this, item, key),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        stopService(Intent(this, WatchTodayReadoutService::class.java))
        if (ownKey != key) {
            releasePlayer(); vibrator?.cancel()
            ownKey = key; activeKey = key
            WatchReminders.refreshAudibleClock(this)
            granted = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            runCatching { vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 450, 250, 450, 1600), 0)) }
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            if (uri != null) runCatching {
                val media = MediaPlayer(); player = media
                media.setAudioAttributes(attributes); media.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
                media.setDataSource(this, uri); media.isLooping = true
                media.setOnPreparedListener { if (!destroyed && player === media) { prepared = true; playIfReady() } }
                media.setOnErrorListener { _, _, _ -> releasePlayer(); true }
                media.prepareAsync()
            }.onFailure { releasePlayer() }
        }
        handler.removeCallbacks(check); handler.postDelayed(check, 5_000L)
        return START_STICKY
    }
    private fun playIfReady() {
        if (destroyed || !prepared || !granted) return
        val state = WatchReminders.status(this)
        if (state.alarm == null || state.occurrenceKey != ownKey) { stopSelf(); return }
        runCatching { if (player?.isPlaying == false) player?.start() }
    }
    private fun releasePlayer() {
        prepared = false
        player?.let { runCatching { it.stop() }; runCatching { it.release() } }; player = null
    }
    override fun onDestroy() {
        destroyed = true; handler.removeCallbacksAndMessages(null)
        releasePlayer(); vibrator?.cancel(); audio.abandonAudioFocusRequest(focus)
        if (activeKey == ownKey) activeKey = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object {
        @Volatile var activeKey: String? = null
            private set
        internal fun start(context: Context) { context.startForegroundService(Intent(context, WatchAlarmService::class.java)) }
        internal fun stop(context: Context) { context.stopService(Intent(context, WatchAlarmService::class.java)) }
    }
}
