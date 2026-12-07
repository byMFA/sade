package dev.sade.app.speech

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
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import dev.sade.app.R
import dev.sade.app.data.EventStore
import dev.sade.app.reminders.ReminderScheduler
import dev.sade.core.TodayAgendaSpeech
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors
import java.util.Locale

/** User-initiated, finite readout on media volume. It never uses the microphone or alarm stream. */
class TodayReadoutService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var engine: TextToSpeech? = null
    private var configuredSelection: SavedReadoutVoice? = null
    private var engineGeneration = 0
    private var ready = false
    @Volatile private var destroyed = false
    @Volatile private var generation = 0
    private var pending: List<String>? = null
    private var finalUtterance = ""
    private lateinit var audio: AudioManager
    private lateinit var focus: AudioFocusRequest
    private var focusGranted = false
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val timeout = Runnable { fail("Sesli okuma başlatılamadı. Türkçe ses paketini kontrol et.") }
    private val completionTimeout = Runnable { fail("Sesli okuma tamamlanamadı. Yeniden deneyebilirsin.") }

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
                        focusGranted = false; engine?.stop(); stopSelf()
                    }
                }
            }, handler).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { stopSelf(startId); return START_NOT_STICKY }
        if (alarmNeedsAcknowledgment()) {
            Toast.makeText(this, "Önce en yakın planı Farkındayım ile onayla.", Toast.LENGTH_LONG).show()
            stopSelf(startId); return START_NOT_STICKY
        }
        foreground()
        generation++
        val ownGeneration = generation
        finalUtterance = ""; pending = null; engine?.stop()
        handler.removeCallbacks(completionTimeout)
        handler.removeCallbacks(timeout); handler.postDelayed(timeout, 30_000)
        worker.execute {
            val chunks = runCatching {
                val zone = ZoneId.systemDefault()
                TodayAgendaSpeech.chunks(TodayAgendaSpeech.sentences(EventStore(this).all(), LocalDate.now(zone), zone), TextToSpeech.getMaxSpeechInputLength())
            }
            handler.post {
                if (!destroyed && ownGeneration == generation) {
                    chunks.onSuccess { pending = it; initializeOrSpeak() }
                        .onFailure { fail("Takvim okunamadı. Uygulamadan planlarını kontrol et.") }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun initializeOrSpeak() {
        val selected = ReadoutVoices.selected(this)
        if (engine != null && configuredSelection == selected) { speakIfReady(); return }
        engine?.stop(); engine?.shutdown(); engine = null; ready = false
        configuredSelection = selected
        val installedEngines = ReadoutVoices.engines(this)
        if (installedEngines.isEmpty()) {
            fail("Telefonunda sesli okuma motoru bulunamadı. Ayarlar → Seslendirme sesi bölümünü kontrol et.")
            return
        }
        if (selected != null && installedEngines.none { it.packageName == selected.engine }) {
            fail("Seçtiğin ses motoru bulunamadı. Ayarlar → Seslendirme sesi bölümünden yeniden seç.")
            return
        }
        val requestedEngine = selected?.engine ?: installedEngines.first().packageName
        val ownEngineGeneration = ++engineGeneration
        engine = TextToSpeech(this, { result ->
            handler.post {
                if (!destroyed && ownEngineGeneration == engineGeneration) {
                    if (result != TextToSpeech.SUCCESS) fail("Telefonunda sesli okuma hizmeti başlatılamadı.")
                    else {
                        val tts = engine ?: return@post
                        val available = runCatching {
                            var voices = ReadoutVoices.available(tts)
                            if (selected == null && voices.isEmpty()) {
                                // Some engines only expose their language data after it is selected.
                                tts.setLanguage(Locale.forLanguageTag("tr-TR"))
                                voices = ReadoutVoices.available(tts)
                            }
                            voices
                        }.getOrElse {
                            fail("Ses paketleri okunamadı. Ayarlar → Seslendirme sesi bölümünü kontrol et.")
                            return@post
                        }
                        val voice = if (selected != null) available.firstOrNull { it.name == selected.name }
                            else ReadoutVoices.automaticVoice(available)
                        if (voice == null) {
                            fail(if (selected != null) "Seçtiğin ses kullanılamıyor. Ayarlar → Seslendirme sesi bölümünden ses paketini kontrol et."
                                else "Türkçe ses paketi bulunamadı. Ayarlar → Seslendirme sesi bölümünden Türkçe ses indir.")
                            return@post
                        }
                        if (tts.setVoice(voice) != TextToSpeech.SUCCESS) {
                            fail("Seçtiğin ses başlatılamadı. Ayarlar → Seslendirme sesi bölümünden ses paketini kontrol et.")
                            return@post
                        }
                        // Keep the recorded voice's natural pitch. Lowering a female voice is not a male voice.
                        tts.setPitch(1f)
                        tts.setSpeechRate(.95f)
                        tts.setAudioAttributes(attributes)
                        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                handler.post {
                                    if (!destroyed && utteranceId?.startsWith("$generation:") == true) {
                                        handler.removeCallbacks(timeout)
                                        handler.removeCallbacks(completionTimeout)
                                        handler.postDelayed(completionTimeout, 300_000L)
                                    }
                                }
                            }
                            override fun onDone(utteranceId: String?) {
                                handler.post {
                                    if (!destroyed && utteranceId?.startsWith("$generation:") == true) {
                                        handler.removeCallbacks(completionTimeout)
                                        if (utteranceId == finalUtterance) stopSelf()
                                        else handler.postDelayed(completionTimeout, 300_000L)
                                    }
                                }
                            }
                            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                                handler.post { if (!destroyed && utteranceId?.startsWith("$generation:") == true) stopSelf() }
                            }
                            @Deprecated("Platform callback") override fun onError(utteranceId: String?) {
                                handler.post { if (!destroyed && utteranceId?.startsWith("$generation:") == true) fail("Sesli okuma tamamlanamadı.") }
                            }
                        })
                        ready = true
                        speakIfReady()
                    }
                }
            }
        }, requestedEngine)
    }

    private fun speakIfReady() {
        if (!ready) return
        val words = pending ?: return
        // An alarm can become due while the voice engine is initializing. Never duck it.
        if (alarmNeedsAcknowledgment()) {
            fail("Önce en yakın planı Farkındayım ile onayla.")
            return
        }
        if (!focusGranted) {
            focusGranted = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!focusGranted) return
        }
        pending = null
        val tts = engine ?: return
        // Keep the initial 30-second timer until the engine actually starts a word.
        // A successful queue call alone does not guarantee a functioning voice package.
        finalUtterance = "$generation:${words.lastIndex}"
        words.forEachIndexed { index, text ->
            if (tts.speak(text, if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "$generation:$index") == TextToSpeech.ERROR) {
                fail("Sesli okuma başlatılamadı."); return
            }
        }
    }

    private fun foreground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Planları sesli oku", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
        val stop = PendingIntent.getService(this, 0, Intent(this, TodayReadoutService::class.java).setAction(STOP)
            .setData(Uri.parse("sade://readout/stop")), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.widget_reminder_icon)
            .setContentTitle("Bugünün planları").setContentText("Sesli okunuyor")
            .setCategory(Notification.CATEGORY_SERVICE).setOngoing(true).setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, "Durdur", stop).build()).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(ID, notification)
    }
    private fun fail(message: String) {
        if (destroyed) return
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        stopSelf()
    }
    private fun alarmNeedsAcknowledgment() = runCatching { ReminderScheduler.status(this).alarm != null }.getOrDefault(false)
    override fun onDestroy() {
        destroyed = true; generation++; engineGeneration++
        handler.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        engine?.stop(); engine?.shutdown(); engine = null
        audio.abandonAudioFocusRequest(focus)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "sade_today_readout"
        private const val ID = 8130
        private const val STOP = "dev.sade.app.STOP_READOUT"
        fun pendingIntent(context: Context): PendingIntent = PendingIntent.getForegroundService(context, 0,
            Intent(context, TodayReadoutService::class.java).setAction("dev.sade.app.READ_TODAY")
                .setData(Uri.parse("sade://readout/today")), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
