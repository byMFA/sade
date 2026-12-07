package dev.sade.wear

import android.app.Activity
import android.os.Bundle
import android.widget.Toast

/** Tile user action becomes a visible activity before starting media playback on Android 15+. */
class WatchReadoutActivity : Activity() {
    private var started = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        started = savedInstanceState?.getBoolean("readoutStarted") ?: false
    }

    override fun onResume() {
        super.onResume()
        if (!started) {
            started = true
            runCatching { WatchTodayReadoutService.start(this) }
                .onFailure { Toast.makeText(this, "Sesli okuma açılamadı. Saatte sade’yi açıp tekrar dene.", Toast.LENGTH_LONG).show() }
        }
        window.decorView.post { finish() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("readoutStarted", started)
        super.onSaveInstanceState(outState)
    }
}
