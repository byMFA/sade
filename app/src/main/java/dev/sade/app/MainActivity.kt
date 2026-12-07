package dev.sade.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.sade.app.ui.SadeApp
import dev.sade.app.google.GoogleCalendarSync
import dev.sade.app.prayer.PrayerUpdates
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private var calendarObserver: java.io.Closeable? = null
    private var voiceRequest by mutableIntStateOf(0)
    private var eventRequest by mutableStateOf<String?>(null)
    private var eventSequence by mutableIntStateOf(0)
    private var reminderRequest by mutableIntStateOf(0)
    private var calendarDay by mutableStateOf<String?>(null)
    private var calendarSequence by mutableIntStateOf(0)
    private var calendarAdd by mutableStateOf(false)
    private var prayerRequest by mutableIntStateOf(0)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent.action == ACTION_VOICE && savedInstanceState == null) voiceRequest++
        if (savedInstanceState == null) openEventIntent(intent)
        setContent { SadeApp(voiceRequest, eventRequest, eventSequence, reminderRequest, calendarDay, calendarSequence, calendarAdd, prayerRequest) }
    }

    override fun onResume() {
        super.onResume()
        calendarObserver?.close()
        calendarObserver = GoogleCalendarSync.observe(this)
        GoogleCalendarSync.refreshAsync(this)
        PrayerUpdates.ensureScheduled(this)
    }

    override fun onStop() {
        calendarObserver?.close()
        calendarObserver = null
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ACTION_VOICE) voiceRequest++
        openEventIntent(intent)
    }

    private fun openEventIntent(intent: Intent) {
        if (intent.getBooleanExtra("show_prayer_times", false)) {
            prayerRequest++
            return
        }
        if (intent.getBooleanExtra("show_reminder", false)) {
            reminderRequest++
            return
        }
        val addDay = intent.getStringExtra("add_event_on_day")
        val day = (addDay ?: intent.getStringExtra("calendar_day"))?.takeIf { it.length == 10 }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.takeIf { it.year in 1900..3000 }
        if (day != null || intent.getBooleanExtra("show_month_board", false)) {
            calendarDay = (day ?: LocalDate.now()).toString()
            calendarAdd = addDay != null && day != null
            calendarSequence++
            return
        }
        intent.getStringExtra("event_id")?.let { eventRequest = it; eventSequence++ }
    }

    companion object { const val ACTION_VOICE = "dev.sade.app.VOICE" }
}
