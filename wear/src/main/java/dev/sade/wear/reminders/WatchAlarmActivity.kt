package dev.sade.wear.reminders

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import dev.sade.wear.WatchPriorityColors
import dev.sade.wear.R
import dev.sade.wear.WatchDataService
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

/** A temporary native alarm surface; the watch face itself is never modified. */
class WatchAlarmActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var source: String? = null
    private var key: String? = null
    private var acknowledging = false
    private var registered = false
    private lateinit var title: TextView
    private lateinit var time: TextView
    private lateinit var acknowledge: Button
    private val refresh = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { render() }
    }
    private val check = object : Runnable {
        override fun run() { if (render()) handler.postDelayed(this, 1_000L) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        source = intent.getStringExtra(WatchReminders.EXTRA_SOURCE)
        key = intent.getStringExtra(WatchReminders.EXTRA_KEY)
        // Reject old/edit/acknowledged/end-of-event intents before waking the screen.
        if (WatchReminders.currentAlarm(this, source, key) == null) { finishAndRemoveTask(); return }
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        makeContent()
        render()
        // This foreground Activity may start audio too; the broadcast clock remains independent.
        runCatching { WatchAlarmService.start(this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val incomingSource = intent.getStringExtra(WatchReminders.EXTRA_SOURCE)
        val incomingKey = intent.getStringExtra(WatchReminders.EXTRA_KEY)
        // An obsolete notification must not replace a different, still-valid alarm surface.
        if (WatchReminders.currentAlarm(this, incomingSource, incomingKey) == null &&
            WatchReminders.currentAlarm(this, source, key) != null) return
        setIntent(intent)
        source = incomingSource
        key = incomingKey
        acknowledging = false
        if (::title.isInitialized && render()) runCatching { WatchAlarmService.start(this) }
    }

    private fun makeContent() {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density + .5f).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(30), dp(23), dp(30), dp(23))
        }
        val font = resources.getFont(R.font.hanken)
        time = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
            typeface = font
            setPadding(0, dp(4), 0, dp(9))
        }
        title = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 22f
            typeface = Typeface.create(font, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true; isVerticalScrollBarEnabled = false
            addView(title, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        acknowledge = Button(this).apply {
            text = "Farkındayım"; isAllCaps = false; textSize = 15f
            typeface = Typeface.create(font, Typeface.BOLD)
            setTextColor(0xFF811F23.toInt())
            background = GradientDrawable().apply { setColor(0xFFFFF0E9.toInt()); cornerRadius = dp(28).toFloat() }
            minHeight = dp(45)
            setOnClickListener { acknowledgeCurrent() }
        }
        content.addView(time)
        content.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        content.addView(acknowledge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(45)).apply { topMargin = dp(10) })
        setContentView(content)
    }

    /** A phone acknowledgment or plan edit dismisses this surface without waiting for user input. */
    private fun render(): Boolean {
        if (isFinishing || isDestroyed) return false
        val item = WatchReminders.currentAlarm(this, source, key)
        if (item == null) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            finishAndRemoveTask()
            return false
        }
        if (!::title.isInitialized) return false
        window.decorView.setBackgroundColor(WatchPriorityColors.alarmBackground(item.priority))
        title.setTextColor(WatchPriorityColors.alarmForeground(item.priority))
        time.setTextColor(WatchPriorityColors.alarmForeground(item.priority))
        title.text = item.title
        time.text = DateTimeFormatter.ofPattern("HH.mm", Locale.forLanguageTag("tr-TR"))
            .format(Instant.ofEpochMilli(item.startEpochMillis).atZone(ZoneId.systemDefault()))
        acknowledge.isEnabled = !acknowledging
        return true
    }

    private fun acknowledgeCurrent() {
        if (acknowledging || WatchReminders.currentAlarm(this, source, key) == null) { render(); return }
        val currentKey = key ?: return
        val currentSource = source ?: return
        acknowledging = true; acknowledge.isEnabled = false
        worker.execute {
            val ok = runCatching { WatchReminders.acknowledge(applicationContext, currentKey, currentSource) }.getOrDefault(false)
            handler.post {
                if (!isDestroyed && !isFinishing) {
                    if (key != currentKey || source != currentSource) { render(); return@post }
                    acknowledging = false
                    if (ok) finishAndRemoveTask() else render()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (!registered && !isFinishing) {
            ContextCompat.registerReceiver(this, refresh, IntentFilter(WatchDataService.ACTION_REFRESH), ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
        }
        handler.removeCallbacks(check)
        if (!isFinishing) handler.post(check)
    }
    override fun onStop() {
        handler.removeCallbacks(check)
        if (registered) { unregisterReceiver(refresh); registered = false }
        super.onStop()
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
    companion object { private val worker = Executors.newSingleThreadExecutor() }
}
