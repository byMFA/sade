package dev.sade.app.speech

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import dev.sade.core.ReadoutVoiceCandidate
import dev.sade.core.ReadoutVoicePolicy

data class SavedReadoutVoice(val engine: String, val name: String)
data class ReadoutEngine(val packageName: String, val label: String)

object ReadoutVoices {
    private const val PREFS = "sade_readout_voice"

    fun selected(context: Context): SavedReadoutVoice? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val engine = prefs.getString("engine", null) ?: return null
        val name = prefs.getString("voice", null) ?: return null
        return SavedReadoutVoice(engine, name)
    }

    fun save(context: Context, engine: String, name: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("engine", engine).putString("voice", name).apply()
    }

    /** No saved selection uses the phone's default engine and its best installed Turkish voice. */
    fun useAutomatic(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun systemDefaultEngine(context: Context): String? = runCatching {
        Settings.Secure.getString(context.contentResolver, "tts_default_synth")
    }.getOrNull()?.takeIf { it.isNotBlank() }

    fun preferredEngine(context: Context): String? = engines(context).firstOrNull()?.packageName

    @Suppress("DEPRECATION")
    fun engines(context: Context): List<ReadoutEngine> {
        val preferred = systemDefaultEngine(context)
        return context.packageManager
            .queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
            .map { ReadoutEngine(it.serviceInfo.packageName, it.loadLabel(context.packageManager).toString()) }
            .distinctBy { it.packageName }
            .sortedWith(compareByDescending<ReadoutEngine> { it.packageName == preferred }
                .thenByDescending { it.packageName == "com.samsung.SMT" }.thenBy { it.label })
    }

    fun candidate(voice: Voice) = ReadoutVoiceCandidate(
        voice.name, voice.locale.language, voice.quality, voice.latency,
        voice.isNetworkConnectionRequired, voice.features ?: emptySet(),
    )

    fun available(tts: TextToSpeech): List<Voice> {
        val all = tts.voices.orEmpty().toMutableList()
        // Legacy engines may expose only the active voice after setLanguage.
        runCatching { tts.voice }.getOrNull()?.let { all.add(it) }
        val voices = all.associateBy { it.name }
        return ReadoutVoicePolicy.ranked(voices.values.map(::candidate)).mapNotNull { voices[it.name] }
    }

    /** Quality order comes from the engine; opaque voice IDs never imply gender. */
    fun automaticVoice(voices: List<Voice>): Voice? {
        val byName = voices.associateBy { it.name }
        val ranked = ReadoutVoicePolicy.ranked(voices.map(::candidate)).mapNotNull { byName[it.name] }
        return ranked.firstOrNull { ReadoutVoicePolicy.gender(candidate(it)) == ReadoutVoicePolicy.Gender.MALE }
            ?: ranked.firstOrNull()
    }

    fun qualityLabel(voice: Voice): String = when {
        voice.quality >= Voice.QUALITY_VERY_HIGH -> "Çok yüksek kalite"
        voice.quality >= Voice.QUALITY_HIGH -> "Yüksek kalite"
        voice.quality >= Voice.QUALITY_NORMAL -> "Standart kalite"
        else -> "Temel kalite"
    }
}
