package dev.sade.wear

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.Wearable
import dev.sade.wear.reminders.WatchReminders
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class WatchActivity : Activity(), DataClient.OnDataChangedListener {
    private lateinit var repository: WatchRepository
    private lateinit var content: LinearLayout
    private var connected = false
    private var speechOpen = false
    private var todayView = false
    private var acknowledging = false
    private var localMessage = ""
    private val locale = Locale.forLanguageTag("tr-TR")
    private val backgroundColor = Color.rgb(25, 29, 24)
    private val cream = Color.rgb(245, 242, 234)
    private val muted = Color.rgb(164, 173, 153)
    private val refreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { render() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = WatchRepository(this)
        todayView = savedInstanceState?.getBoolean("today_view") ?: false
        window.statusBarColor = backgroundColor
        val scroll = ScrollView(this).apply {
            setBackgroundColor(backgroundColor)
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            isFocusable = true
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(27), dp(26), dp(27), dp(34))
        }
        scroll.addView(content)
        setContentView(scroll)
        render()
        if (savedInstanceState == null) {
            val voiceLaunch = intent.action == ACTION_VOICE || intent.getBooleanExtra(EXTRA_START_VOICE, false)
            launchRequestedVoice(intent)
            if (!voiceLaunch) requestReminderPermissionIfNeeded()
        }
    }

    private fun requestReminderPermissionIfNeeded() {
        val prefs = getSharedPreferences("sade_watch_settings", Context.MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 && !speechOpen && !isFinishing && !prefs.getBoolean("notification_prompted", false)) {
            prefs.edit().putBoolean("notification_prompted", true).apply()
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_REQUEST)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchRequestedVoice(intent)
    }

    private fun launchRequestedVoice(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_SHOW_REMINDER, false)) {
            todayView = true
            intent.removeExtra(EXTRA_SHOW_REMINDER)
            render()
        }
        if (intent.getBooleanExtra(EXTRA_SHOW_TODAY, false)) {
            todayView = true
            intent.removeExtra(EXTRA_SHOW_TODAY)
            render()
        }
        if (intent.action != ACTION_VOICE && !intent.getBooleanExtra(EXTRA_START_VOICE, false)) return
        intent.removeExtra(EXTRA_START_VOICE)
        content.post { if (!isFinishing && !speechOpen) startVoice() }
    }

    override fun onResume() {
        super.onResume()
        WatchReminders.reschedule(this)
        val filter = IntentFilter(WatchDataService.ACTION_REFRESH)
        ContextCompat.registerReceiver(this, refreshReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        runCatching {
            Wearable.getDataClient(this).addListener(this)
            refresh()
        }.onFailure { localMessage = "Google Play hizmetleri kullanılamıyor."; render() }
    }

    override fun onPause() {
        runCatching { unregisterReceiver(refreshReceiver) }
        runCatching { Wearable.getDataClient(this).removeListener(this) }
        super.onPause()
    }

    private fun refresh() {
        runCatching {
            repository.retryPending()
            Wearable.getDataClient(this).dataItems.addOnSuccessListener { buffer ->
                try { for (item in buffer) repository.consume(item) } finally { buffer.release() }
                render()
            }.addOnFailureListener { localMessage = "Saat verileri alınamadı. Yenile ile tekrar dene."; render() }
            Wearable.getNodeClient(this).connectedNodes.addOnSuccessListener { nodes ->
                connected = nodes.isNotEmpty()
                for (node in nodes) Wearable.getMessageClient(this)
                    .sendMessage(node.id, "/sade/request-sync", byteArrayOf())
                render()
            }.addOnFailureListener { connected = false; render() }
        }.onFailure { localMessage = "Telefon bağlantısı kullanılamıyor."; render() }
    }

    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) if (event.type == DataEvent.TYPE_CHANGED) repository.consume(event.dataItem)
        runOnUiThread { render() }
    }

    private fun render() {
        if (!::content.isInitialized) return
        content.removeAllViews()
        text("sade.", 32f, cream, center = true, serif = true)
        val today = Instant.now().atZone(ZoneId.systemDefault())
        text(today.format(DateTimeFormatter.ofPattern("d MMMM · EEEE", locale)), 11f, muted, true)
        space(12)
        val reminder = WatchReminders.status(this)
        val nearest = reminder.nearest
        val reminderKey = reminder.occurrenceKey
        if (nearest != null && reminderKey != null && !reminder.acknowledged &&
            WatchReminders.canAcknowledge(this)) {
            val panel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(if (reminder.urgent != null) WatchPriorityColors.alarmBackground(nearest.priority) else Color.rgb(48, 56, 43))
                }
            }
            panel.addView(TextView(this).apply {
                text = nearest.title; textSize = 17f; setTextColor(if (reminder.urgent != null) WatchPriorityColors.alarmForeground(nearest.priority) else WatchPriorityColors.accent(nearest.priority)); gravity = Gravity.CENTER
                typeface = resources.getFont(R.font.hanken); maxLines = 4
            }, LinearLayout.LayoutParams(-1, -2))
            panel.addView(TextView(this).apply {
                text = Instant.ofEpochMilli(nearest.startEpochMillis).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("d MMM · HH:mm", locale))
                textSize = 11f; setTextColor(if (reminder.urgent != null) WatchPriorityColors.alarmForeground(nearest.priority) else cream); gravity = Gravity.CENTER
                setPadding(0, dp(5), 0, dp(6))
            }, LinearLayout.LayoutParams(-1, -2))
            panel.addView(Button(this).apply {
                text = if (acknowledging) "Kaydediliyor…" else "Farkındayım"; isAllCaps = false
                textSize = 13f; isEnabled = !acknowledging
                setOnClickListener {
                    if (!acknowledging) {
                        acknowledging = true; render()
                        Thread {
                            val accepted = runCatching { WatchReminders.acknowledge(this@WatchActivity, reminderKey) }.getOrDefault(false)
                            runOnUiThread {
                                acknowledging = false
                                if (!accepted) localMessage = "En yakın plan değişti. Yeniden kontrol et."
                                render()
                            }
                        }.start()
                    }
                }
            }, LinearLayout.LayoutParams(-1, dp(44)))
            content.addView(panel, LinearLayout.LayoutParams(-1, -2))
            space(12)
        }
        button(if (speechOpen) "Dinleniyor…" else "Sesle ekle", true) { startVoice() }.isEnabled = !speechOpen && reminder.alarm == null
        space(8)
        button("Bugünü sesli oku", false) {
            runCatching { WatchTodayReadoutService.start(this) }
                .onFailure { localMessage = "Sesli okuma başlatılamadı."; render() }
        }.isEnabled = !speechOpen && reminder.alarm == null
        space(8)
        button(if (todayView) "Yaklaşanları göster" else "Bugünün tamamı", false) {
            todayView = !todayView; render()
        }
        space(8)
        val pending = repository.pendingCount()
        val status = when {
            localMessage.isNotBlank() -> localMessage
            pending > 0 -> "$pending komut telefon onayı bekliyor."
            else -> repository.status()
        }
        if (status.isNotBlank()) { text(status, 12f, muted, true); space(12) }
        space(6)
        text(if (todayView) "BUGÜN" else "YAKLAŞAN", 10f, muted)
        space(8)
        val events = if (todayView) repository.todayEvents() else repository.events().take(5)
        if (events.isEmpty()) {
            text(if (repository.updatedAt() == 0L) "Telefondaki Sade’yi açıp eşitle." else if (todayView) "Bugün için plan yok." else "Önünde sakin bir takvim var.", 14f, cream)
        }
        for ((index, event) in events.withIndex()) {
            if (index > 0) { space(10); divider(); space(10) }
            val start = Instant.ofEpochMilli(event.startEpochMillis).atZone(ZoneId.systemDefault())
            val date = if (event.allDay) start.format(DateTimeFormatter.ofPattern("d MMM · 'Tüm gün'", locale))
                else start.format(DateTimeFormatter.ofPattern(if (todayView) "HH:mm" else "d MMM · HH:mm", locale))
            text(date, 11f, muted)
            text(event.title, 16f, WatchPriorityColors.eventAccent(event, backgroundColor)).apply {
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            }
        }
        if (todayView && !repository.todayComplete()) {
            space(10)
            text("Son eşitlenen planlar. Diğer planlar için telefonu kontrol et.", 11f, muted, true)
        }
        space(18)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            text("Hatırlatmalar için bildirim izni gerekli.", 11f, muted, true)
            button("Bildirimleri aç", false) {
                runCatching { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
                    .onFailure { localMessage = "Saat ayarlarından sade bildirimlerini aç."; render() }
            }
            space(8)
        }
        if (!WatchReminders.canScheduleExactAlarms(this)) {
            button("Alarm iznini aç", false) {
                runCatching { startActivity(WatchReminders.exactAlarmSettingsIntent(this)) }
                    .onFailure { localMessage = "Saat ayarlarından Alarmlar ve hatırlatıcılar erişimini aç."; render() }
            }
            space(8)
        }
        button("Yenile", false) { localMessage = ""; refresh() }
        space(8)
        button("Kart ekleme", false) {
            AlertDialog.Builder(this).setTitle("sade kartını ekle")
                .setMessage("Saat yüzünde sola kaydır. Kart ekle (+) bölümünü aç ve sade · Günlük plan kartını seç.\n\nGalaxy Wearable → Kartlar bölümünden de ekleyebilirsin.")
                .setPositiveButton("Tamam", null).show()
        }
        space(6)
        text(if (connected) "Telefon bağlı" else "Telefon bağlantısı bekleniyor", 10f, muted, true)
        if (repository.updatedAt() > 0) {
            val synced = Instant.ofEpochMilli(repository.updatedAt()).atZone(ZoneId.systemDefault())
            val pattern = if (synced.toLocalDate() == today.toLocalDate()) "HH:mm" else "d MMM HH:mm"
            text("Son eşitleme ${synced.format(DateTimeFormatter.ofPattern(pattern, locale))}", 10f, muted, true)
        }
    }

    private fun startVoice() {
        if (speechOpen) return
        if (WatchReminders.status(this).alarm != null) {
            localMessage = "Önce en yakın planı Farkındayım ile onayla."
            render(); return
        }
        stopService(Intent(this, WatchTodayReadoutService::class.java))
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Yarın 13’te basket antrenmanı ekle")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            speechOpen = true
            localMessage = ""
            startActivityForResult(intent, VOICE_REQUEST)
            render()
        } catch (_: ActivityNotFoundException) {
            speechOpen = false
            localMessage = "Saatte Türkçe ses tanımayı etkinleştir."
            render()
        } catch (_: Exception) {
            speechOpen = false
            localMessage = "Mikrofon açılamadı. Saat izinlerini kontrol et."
            render()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == NOTIFICATION_REQUEST) {
            WatchReminders.reschedule(this)
            render()
        }
    }

    @Deprecated("Wear speech recognition returns through the platform Activity callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != VOICE_REQUEST) return
        speechOpen = false
        if (resultCode == RESULT_OK) {
            val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) {
                runCatching { repository.enqueue(text) }
                    .onFailure { localMessage = it.message ?: "Komut gönderilemedi." }
            } else localMessage = "Seni duyamadım. Tekrar dene."
        }
        render()
        requestReminderPermissionIfNeeded()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("today_view", todayView)
        super.onSaveInstanceState(outState)
    }

    private fun text(value: String, size: Float, color: Int, center: Boolean = false, serif: Boolean = false): TextView {
        val view = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            gravity = if (center) Gravity.CENTER else Gravity.START
            typeface = resources.getFont(if (serif) R.font.cormorant else R.font.hanken)
            includeFontPadding = false
            setPadding(0, dp(2), 0, dp(2))
        }
        content.addView(view, LinearLayout.LayoutParams(-1, -2))
        return view
    }

    private fun button(label: String, filled: Boolean, click: () -> Unit): Button {
        val view = Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            typeface = resources.getFont(R.font.hanken)
            setTextColor(if (filled) Color.rgb(25, 29, 24) else cream)
            minHeight = dp(44)
            minimumHeight = dp(44)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(25).toFloat()
                setColor(if (filled) Color.rgb(199, 210, 168) else Color.TRANSPARENT)
                if (!filled) setStroke(dp(1), Color.rgb(71, 79, 64))
            }
            setOnClickListener { click() }
        }
        content.addView(view, LinearLayout.LayoutParams(-1, dp(44)))
        return view
    }

    private fun space(height: Int) { content.addView(View(this), LinearLayout.LayoutParams(1, dp(height))) }
    private fun divider() { content.addView(View(this).apply { setBackgroundColor(Color.rgb(55, 63, 49)) }, LinearLayout.LayoutParams(-1, dp(1))) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    companion object {
        private const val VOICE_REQUEST = 42
        private const val NOTIFICATION_REQUEST = 43
        const val EXTRA_SHOW_REMINDER = "show_reminder"
        const val EXTRA_START_VOICE = "start_voice"
        const val EXTRA_SHOW_TODAY = "show_today"
        const val ACTION_VOICE = "dev.sade.wear.VOICE"
    }
}
