package dev.sade.app

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.sade.app.widget.CalendarWidgets
import dev.sade.app.widget.MonthCalendarWidgetProvider
import dev.sade.app.widget.WeekCalendarWidgetProvider
import kotlin.math.roundToInt

/** Real, disposable widget host for native scrolling/resize checks; absent from release APKs. */
class CalendarWidgetProbeActivity : Activity() {
    private lateinit var manager: AppWidgetManager
    private lateinit var host: AppWidgetHost
    private lateinit var frame: FrameLayout
    private lateinit var status: TextView
    private var widgetView: AppWidgetHostView? = null
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var targetHeight = 96
    private var bound = false
    private val provider by lazy {
        ComponentName(this, if (intent.getBooleanExtra("monthly", false)) MonthCalendarWidgetProvider::class.java
        else WeekCalendarWidgetProvider::class.java)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        targetHeight = intent.getIntExtra("height", 96).coerceIn(50, 600)
        manager = AppWidgetManager.getInstance(this)
        // This host is separate from launcher hosts; only the one ID allocated below is deleted.
        val hostId = 0x534144 + (SystemClock.uptimeMillis() % 1_000_000L).toInt()
        host = AppWidgetHost(this, hostId)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.rgb(21, 25, 20))
        }
        root.addView(TextView(this).apply {
            text = "Takvim widget testi"
            textSize = 18f
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(-1, -2))
        status = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.rgb(201, 214, 183))
            setPadding(0, dp(5), 0, dp(8))
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        val sizes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun addSize(label: String, height: Int) {
            sizes.addView(Button(this).apply {
                text = label
                textSize = 11f
                setOnClickListener { targetHeight = height; applySize() }
            }, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        addSize("Küçük widget", 96)
        addSize("Büyük widget", 500)
        addSize("Dar widget", 50)
        root.addView(sizes, LinearLayout.LayoutParams(-1, -2))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(this).apply {
            text = "Yenile"
            textSize = 11f
            setOnClickListener { if (bound) refreshProvider() else requestBinding() }
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        actions.addView(Button(this).apply {
            text = "Testi kapat"
            textSize = 11f
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        root.addView(actions, LinearLayout.LayoutParams(-1, -2))
        frame = FrameLayout(this).apply {
            setPadding(0, 0, 0, 0)
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> showStatus() }
        }
        root.addView(frame, LinearLayout.LayoutParams(dp(WIDTH_DP), dp(targetHeight)).apply { topMargin = dp(8) })
        setContentView(root)
        widgetId = host.allocateAppWidgetId()
        requestBinding()
    }

    override fun onStart() {
        super.onStart()
        host.startListening()
    }

    override fun onStop() {
        host.stopListening()
        super.onStop()
    }

    override fun onDestroy() {
        host.stopListening()
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) host.deleteAppWidgetId(widgetId)
        super.onDestroy()
    }

    private fun requestBinding() {
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        if (manager.getAppWidgetInfo(widgetId) != null || manager.bindAppWidgetIdIfAllowed(widgetId, provider)) {
            attachWidget()
        } else {
            status.text = "Widget #$widgetId · Yerel widget iznini onayla"
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider)
            }, BIND_REQUEST)
        }
    }

    @Deprecated("Debug-only platform binding flow")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != BIND_REQUEST) return
        if (resultCode == RESULT_OK && manager.getAppWidgetInfo(widgetId) != null) attachWidget()
        else status.text = "Widget #$widgetId · İzin verilmedi; Yenile ile tekrar dene"
    }

    private fun attachWidget() {
        if (bound) return
        val info = manager.getAppWidgetInfo(widgetId) ?: return
        widgetView = host.createView(this, widgetId, info).apply {
            setPadding(0, 0, 0, 0)
            frame.addView(this, FrameLayout.LayoutParams(-1, -1))
        }
        bound = true
        applySize()
    }

    private fun applySize() {
        frame.layoutParams = (frame.layoutParams as LinearLayout.LayoutParams).apply {
            width = dp(WIDTH_DP)
            height = dp(targetHeight)
        }
        val view = widgetView ?: run { showStatus(); return }
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, WIDTH_DP)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, WIDTH_DP)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, targetHeight)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, targetHeight)
            putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
        }
        if (Build.VERSION.SDK_INT >= 31) {
            view.updateAppWidgetSize(Bundle(), listOf(SizeF(WIDTH_DP.toFloat(), targetHeight.toFloat())))
            options.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES,
                arrayListOf(SizeF(WIDTH_DP.toFloat(), targetHeight.toFloat())))
        } else {
            @Suppress("DEPRECATION")
            view.updateAppWidgetSize(Bundle(), WIDTH_DP, targetHeight, WIDTH_DP, targetHeight)
        }
        // No launcher padding is used in this host, so publish its exact content bounds.
        manager.updateAppWidgetOptions(widgetId, options)
        refreshProvider()
        showStatus()
    }

    private fun refreshProvider() {
        sendBroadcast(Intent(CalendarWidgets.REFRESH).setComponent(provider))
    }

    private fun showStatus() {
        val text = "Widget #$widgetId · $WIDTH_DP × $targetHeight dp · ${frame.width} × ${frame.height} px${if (bound) "" else " · Bağlantı bekleniyor"}"
        if (status.text.toString() != text) status.text = text
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    companion object {
        private const val WIDTH_DP = 300
        private const val BIND_REQUEST = 9404
    }
}
