package dev.sade.wear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import dev.sade.wear.reminders.WatchReminders
import dev.sade.core.ReadoutVoiceCandidate
import dev.sade.core.ReadoutVoicePolicy
import dev.sade.core.TodayAgendaSpeech
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.Executors

/** Finite, user-requested daily speech on the watch's media output; no phone/model download. */
class WatchTodayReadoutService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var tts: TextToSpeech? = null
    private var ready = false
    private var destroyed = false
    private var generation = 0
    private var pending: List<String>? = null
    private var finalUtterance = ""
    private lateinit var audio: AudioManager
    private lateinit var focus: AudioFocusRequest
    private var focusGranted = false
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val initializationTimeout = Runnable { fail("Saatin Türkçe ses paketini kontrol et.") }
    private val completionTimeout = Runnable { fail("Sesli okuma tamamlanamadı. Tekrar dene.") }

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes).setAcceptsDelayedFocusGain(true).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change ->
                if (!destroyed) when (change) {
                    AudioManager.AUDIOFOCUS_GAIN -> { focusGranted = true; speakIfReady() }
                    AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                        focusGranted = false; tts?.stop(); stopSelf()
                    }
                }
            }, handler).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { stopSelf(startId); return START_NOT_STICKY }
        if (WatchReminders.status(this).alarm != null) {
            Toast.makeText(this, "Önce en yakın planı Farkındayım ile onayla.", Toast.LENGTH_LONG).show()
            stopSelf(startId); return START_NOT_STICKY
        }
        foreground()
        generation++
        val ownGeneration = generation
        pending = null; finalUtterance = ""; tts?.stop()
        handler.removeCallbacks(completionTimeout)
        handler.removeCallbacks(initializationTimeout)
        handler.postDelayed(initializationTimeout, 30_000)
        worker.execute {
            val words = runCatching {
                val repository = WatchRepository(this)
                check(repository.updatedAt() > 0) { "Planları eşitlemek için telefonda sade’yi aç." }
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                val intro = if (Instant.ofEpochMilli(repository.updatedAt()).atZone(zone).toLocalDate() != today)
                    listOf("Son eşitlenen takvime göre.") else emptyList()
                val plans = repository.todayEvents(today, zone)
                val sentences = TodayAgendaSpeech.sentences(plans, today, zone)
                val spoken = if (repository.todayComplete(today, zone)) sentences
                    else listOf("Son eşitlenen verilerde ${plans.size} plan var. Diğer planlar için telefonu kontrol edebilirsin.") + sentences.drop(1)
                TodayAgendaSpeech.chunks(intro + spoken, TextToSpeech.getMaxSpeechInputLength())
            }
            handler.post {
                if (!destroyed && generation == ownGeneration) {
                    words.onSuccess { pending = it; initializeOrSpeak() }
                        .onFailure { fail(it.message ?: "Takvim okunamadı. Saatte Yenile’ye dokun.") }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun initializeOrSpeak() {
        if (tts != null) { speakIfReady(); return }
        tts = TextToSpeech(this) { status ->
            handler.post {
                if (destroyed) return@post
                val current = tts ?: return@post
                if (status != TextToSpeech.SUCCESS) { fail("Saatin sesli okuma hizmeti açılamadı."); return@post }
                val voices = runCatching {
                    current.setLanguage(Locale.forLanguageTag("tr-TR"))
                    (current.voices.orEmpty() + listOfNotNull(current.voice)).associateBy { it.name }
                }.getOrElse { fail("Saatin Türkçe ses paketini kontrol et."); return@post }
                val ranked = ReadoutVoicePolicy.ranked(voices.values.map { voice ->
                    ReadoutVoiceCandidate(voice.name, voice.locale.language, voice.quality, voice.latency,
                        voice.isNetworkConnectionRequired, voice.features ?: emptySet())
                })
                val choice = ReadoutVoicePolicy.automaticMale(ranked) ?: ranked.firstOrNull()
                val voice = choice?.let { voices[it.name] }
                if (voice == null || current.setVoice(voice) != TextToSpeech.SUCCESS) {
                    fail("Saatinde Türkçe ses yok. Ses paketini kontrol et."); return@post
                }
                current.setPitch(1f); current.setSpeechRate(.95f); current.setAudioAttributes(attributes)
                current.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { handler.post {
                        if (!destroyed && utteranceId?.startsWith("$generation:") == true) {
                            handler.removeCallbacks(initializationTimeout)
                            handler.removeCallbacks(completionTimeout)
                            handler.postDelayed(completionTimeout, 300_000)
                        }
                    } }
                    override fun onDone(utteranceId: String?) { handler.post {
                        if (!destroyed && utteranceId?.startsWith("$generation:") == true) {
                            handler.removeCallbacks(completionTimeout)
                            if (utteranceId == finalUtterance) stopSelf()
                            else handler.postDelayed(completionTimeout, 300_000)
                        }
                    } }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) { handler.post {
                        if (!destroyed && utteranceId?.startsWith("$generation:") == true) stopSelf()
                    } }
                    @Deprecated("Platform callback") override fun onError(utteranceId: String?) { handler.post {
                        if (!destroyed && utteranceId?.startsWith("$generation:") == true) fail("Saat sesli okuyamadı. Tekrar dene.")
                    } }
                })
                ready = true
                speakIfReady()
            }
        }
    }

    private fun speakIfReady() {
        if (!ready) return
        val current = tts ?: return
        val words = pending ?: return
        if (WatchReminders.status(this).alarm != null) { fail("Önce en yakın planı Farkındayım ile onayla."); return }
        if (!focusGranted) {
            focusGranted = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!focusGranted) return
        }
        pending = null
        finalUtterance = "$generation:${words.lastIndex}"
        words.forEachIndexed { index, text ->
            if (current.speak(text, if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                    null, "$generation:$index") == TextToSpeech.ERROR) {
                fail("Saat sesli okuyamadı. Türkçe ses paketini kontrol et."); return
            }
        }
    }

    private fun foreground() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Bugünün planlarını oku", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
        val stop = PendingIntent.getService(this, 0, Intent(this, WatchTodayReadoutService::class.java)
            .setAction(STOP).setData(Uri.parse("sade://watch-readout/stop")),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_sade)
            .setContentTitle("Bugünün planları").setContentText("Saatte sesli okunuyor")
            .setCategory(Notification.CATEGORY_SERVICE).setOnlyAlertOnce(true).setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, "Durdur", stop).build()).build()
        startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
    }

    private fun fail(message: String) {
        if (destroyed) return
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        stopSelf()
    }

    override fun onDestroy() {
        destroyed = true; generation++
        handler.removeCallbacksAndMessages(null)
        worker.shutdownNow(); tts?.stop(); tts?.shutdown(); tts = null
        audio.abandonAudioFocusRequest(focus)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "sade_watch_today_readout"
        private const val ID = 8131
        private const val STOP = "dev.sade.wear.STOP_READOUT"
        fun start(context: Context) {
            androidx.core.content.ContextCompat.startForegroundService(context,
                Intent(context, WatchTodayReadoutService::class.java).setAction("dev.sade.wear.READ_TODAY"))
        }
    }
}
