@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.sade.app.ui

import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.sade.app.reminders.ReminderScheduler
import dev.sade.app.speech.ReadoutVoices
import dev.sade.app.speech.TodayReadoutService
import dev.sade.core.ReadoutVoicePolicy
import java.util.Locale

/** Selects an actual phone voice at its natural pitch; no voice model is bundled. */
@Composable
fun VoiceSettingsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var engines by remember { mutableStateOf(ReadoutVoices.engines(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var voiceRevision by remember { mutableIntStateOf(0) }
    val saved = remember { ReadoutVoices.selected(context) }
    var packageName by remember { mutableStateOf(saved?.engine?.takeIf { selected -> engines.any { it.packageName == selected } }
        ?: ReadoutVoices.preferredEngine(context)) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var voices by remember { mutableStateOf(emptyList<Voice>()) }
    var selectedName by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var previewing by remember { mutableStateOf(false) }
    var previewSequence by remember { mutableIntStateOf(0) }
    var activePreview by remember { mutableStateOf<String?>(null) }
    val handler = remember { Handler(Looper.getMainLooper()) }
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    val attributes = remember { AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build() }
    val previewCleanup = remember { arrayOfNulls<Runnable>(1) }
    val focus = remember { AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes).setWillPauseWhenDucked(true).setOnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
                change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                previewCleanup[0]?.let { stop -> handler.removeCallbacks(stop); stop.run() }
            }
        }.build() }
    val stopPreview = remember { Runnable {
        activePreview = null
        tts?.stop(); audio.abandonAudioFocusRequest(focus); previewing = false
    } }
    SideEffect { previewCleanup[0] = stopPreview }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                engines = ReadoutVoices.engines(context)
                if (engines.none { it.packageName == packageName }) packageName = ReadoutVoices.preferredEngine(context)
                voiceRevision++
            }
            if (event == Lifecycle.Event.ON_STOP) {
                handler.removeCallbacks(stopPreview)
                stopPreview.run()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(packageName, voiceRevision) {
        var active = true
        var session: TextToSpeech? = null
        tts = null; voices = emptyList(); selectedName = null; message = null
        loading = packageName != null
        val initializationTimeout = Runnable {
            if (active && loading) {
                loading = false
                message = "Ses motoru yanıt vermedi. Başka bir motor seçebilir veya ses paketlerini kontrol edebilirsin."
            }
        }
        if (packageName != null) {
            handler.postDelayed(initializationTimeout, 30_000)
            session = TextToSpeech(context, { status ->
                handler.post {
                    if (active) {
                        handler.removeCallbacks(initializationTimeout)
                        loading = false
                        message = null
                        val current = session
                        if (status != TextToSpeech.SUCCESS || current == null) {
                            message = "Ses motoru açılamadı. Başka bir motor seçebilir veya ses paketlerini kontrol edebilirsin."
                        } else {
                            current.setAudioAttributes(attributes)
                            current.setPitch(1f)
                            current.setSpeechRate(.95f)
                            current.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                                override fun onStart(utteranceId: String?) = Unit
                                override fun onDone(utteranceId: String?) {
                                    handler.post { if (active && utteranceId == activePreview) stopPreview.run() }
                                }
                                @Deprecated("Platform callback") override fun onError(utteranceId: String?) {
                                    handler.post { if (active && utteranceId == activePreview) {
                                        stopPreview.run()
                                        message = "Bu ses oynatılamadı. Başka bir ses dene veya ses paketini indir."
                                    } }
                                }
                            })
                            tts = current
                            voices = runCatching {
                                ReadoutVoices.available(current).ifEmpty {
                                    current.setLanguage(Locale.forLanguageTag("tr-TR"))
                                    ReadoutVoices.available(current)
                                }
                            }.getOrDefault(emptyList())
                            selectedName = saved?.takeIf { it.engine == packageName }?.name?.takeIf { name -> voices.any { voice -> voice.name == name } }
                                ?: voices.firstOrNull { ReadoutVoicePolicy.gender(ReadoutVoices.candidate(it)) == ReadoutVoicePolicy.Gender.MALE }?.name
                                ?: voices.firstOrNull()?.name
                        }
                    }
                }
            }, packageName)
        }
        onDispose {
            active = false
            handler.removeCallbacks(initializationTimeout)
            handler.removeCallbacks(stopPreview)
            stopPreview.run()
            session?.stop(); session?.shutdown()
        }
    }

    fun preview(voice: Voice) {
        if (runCatching { ReminderScheduler.status(context).alarm != null }.getOrDefault(false)) {
            message = "Önce en yakın planı Farkındayım ile onayla."
            return
        }
        stopPreview.run()
        context.stopService(Intent(context, TodayReadoutService::class.java))
        val current = tts ?: return
        if (current.setVoice(voice) != TextToSpeech.SUCCESS) {
            message = "Bu ses kullanılamadı. Ses paketini kontrol et."
            return
        }
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            message = "Ses şu anda başka bir uygulama tarafından kullanılıyor."
            return
        }
        message = null; previewing = true
        val previewId = "sade_voice_preview_${++previewSequence}"
        activePreview = previewId
        handler.removeCallbacks(stopPreview); handler.postDelayed(stopPreview, 30_000)
        if (current.speak("Merhaba. Bugün saat on üçte basket antrenmanın var. Ardından kahve molası. Günün güzel geçsin.",
                TextToSpeech.QUEUE_FLUSH, null, previewId) == TextToSpeech.ERROR) {
            stopPreview.run(); message = "Bu ses oynatılamadı. Başka bir ses dene."
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
            .padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Seslendirme sesi", style = MaterialTheme.typography.headlineMedium)
            Text("Telefonundaki Türkçe sesler kullanılır. Erkek ses seçeneği yüklü ses paketine bağlıdır.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = {
                stopPreview.run(); ReadoutVoices.useAutomatic(context); onDismiss()
            }) { Text("Telefonun en iyi sesini kullan") }
            engines.forEach { engine ->
                Row(Modifier.fillMaxWidth().clickable { stopPreview.run(); packageName = engine.packageName }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = packageName == engine.packageName,
                        onClick = { stopPreview.run(); packageName = engine.packageName })
                    Text(engine.label, style = MaterialTheme.typography.titleSmall)
                }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!loading && voices.isEmpty()) Text("Kullanılabilir Türkçe ses yok. Telefonun ses paketlerinden Türkçe ses indir.")
            if (voices.any { ReadoutVoicePolicy.gender(ReadoutVoices.candidate(it)) == ReadoutVoicePolicy.Gender.UNKNOWN }) {
                Text("Bazı ses motorları cinsiyet bilgisini paylaşmıyor. Sesleri dinleyerek seçebilirsin. Kaliteli sesler üstte.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            voices.forEachIndexed { index, voice ->
                val gender = when (ReadoutVoicePolicy.gender(ReadoutVoices.candidate(voice))) {
                    ReadoutVoicePolicy.Gender.MALE -> "Erkek ${index + 1}"
                    ReadoutVoicePolicy.Gender.FEMALE -> "Kadın ${index + 1}"
                    ReadoutVoicePolicy.Gender.UNKNOWN -> "Türkçe ses ${index + 1}"
                }
                Surface(tonalElevation = if (selectedName == voice.name) 3.dp else 0.dp,
                    shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.clickable { selectedName = voice.name }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selectedName == voice.name, onClick = { selectedName = voice.name })
                        Column(Modifier.weight(1f)) {
                            Text(gender, style = MaterialTheme.typography.titleSmall)
                            Text(ReadoutVoices.qualityLabel(voice) + if (voice.isNetworkConnectionRequired) " · İnternet gerekir" else " · Çevrimdışı",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { selectedName = voice.name; preview(voice) }) { Text("Dinle") }
                    }
                }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (previewing) TextButton(onClick = { handler.removeCallbacks(stopPreview); stopPreview.run() }) { Text("Sesi durdur") }
            Button(enabled = selectedName != null && tts != null, modifier = Modifier.fillMaxWidth(), onClick = {
                val selected = selectedName
                val engine = packageName
                if (selected != null && engine != null) { stopPreview.run(); ReadoutVoices.save(context, engine, selected); onDismiss() }
            }) { Text("Bu sesi kullan") }
            TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                handler.removeCallbacks(stopPreview); stopPreview.run()
                runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }.onFailure {
                    runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }
            }) { Text("Telefonun ses paketleri") }
        }
    }
}
