package dev.sade.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One explicitly started utterance; never records in the background. */
class SpeechInput(private val context: Context) {
    var listening by mutableStateOf(false); private set
    var processing by mutableStateOf(false); private set
    var partial by mutableStateOf(""); private set
    private var recognizer: SpeechRecognizer? = null
    private var generation = 0

    fun start(onResult: (String) -> Unit, onError: (String) -> Unit) {
        cancel()
        partial = ""
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("Konuşma tanıma bulunamadı. Telefon ayarlarında Google sesle yazmayı etkinleştirebilir veya komutunu yazabilirsin.")
            return
        }
        val token = generation
        val engine = try { SpeechRecognizer.createSpeechRecognizer(context) }
        catch (_: Exception) { onError("Ses tanıma hizmeti açılamadı. Komutunu yazarak da ekleyebilirsin."); return }
        recognizer = engine
        engine.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { if (token == generation) listening = true }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() { if (token == generation) { listening = false; processing = true } }
            override fun onPartialResults(results: Bundle?) {
                if (token == generation) partial = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onResults(results: Bundle?) {
                if (token != generation) return
                listening = false; processing = false
                val command = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                // A recognition engine can deliver late callbacks; only the first result counts.
                generation++
                if (!command.isNullOrBlank()) { partial = command; onResult(command) }
                else onError("Bir şey duyamadım. Bir kez daha deneyelim.")
            }
            override fun onError(error: Int) {
                if (token != generation) return
                listening = false; processing = false; generation++
                onError(when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Ses eklemek için mikrofon izni gerekli. Komutunu aşağıya da yazabilirsin."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Ses tanıma bağlantısı kurulamadı. İnternetini kontrol et veya komutunu yaz."
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Bir şey duyamadım. Mikrofona dokunup tekrar söyle."
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Türkçe ses tanıma şu an kullanılamıyor. Telefonunun ses ayarlarını kontrol et veya komutunu yaz."
                    else -> "Ses tanıma şu an yanıt vermiyor. Tekrar deneyebilir veya komutunu yazabilirsin."
                })
            }
        })
        try {
            listening = true
            engine.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            })
        } catch (_: Exception) {
            cancel(); onError("Mikrofon açılamadı. Tekrar dene veya komutunu yaz.")
        }
    }

    fun cancel() {
        generation++
        listening = false; processing = false
        recognizer?.cancel(); recognizer?.destroy(); recognizer = null
    }
}
