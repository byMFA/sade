package dev.sade.wear
import android.app.Activity
import android.os.Bundle
import org.json.JSONObject
import java.io.File

/** Disposable-emulator probe; this source set is never part of a release APK. */
class CompanionProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val op = intent.getStringExtra("op").orEmpty()
        val nonce = intent.getStringExtra("nonce").orEmpty()
        val payload = intent.getStringExtra("payload").orEmpty()
        Thread {
            val result = runCatching { execute(op, payload) }.getOrElse { JSONObject().put("error", it.toString()) }
            result.put("nonce", nonce)
            File(cacheDir, "companion-probe.json").writeText(result.toString())
            runOnUiThread { finish() }
        }.start()
    }
    private fun execute(op: String, raw: String): JSONObject {
        val data = if (raw.isBlank()) JSONObject() else JSONObject(raw)
        when (op) {
            "snapshot", "receipt" -> {
                val path = if (op == "snapshot") "/sade/reminders" else "/sade/awareness-result/" + data.getString("id")
                val request = com.google.android.gms.wearable.PutDataMapRequest.create(path)
                request.dataMap.putString(if (op == "snapshot") "snapshot" else "result", if (op == "snapshot") data.toString() else data.getJSONObject("result").toString())
                var bytes = request.asPutDataRequest().data!!
                val item = object : com.google.android.gms.wearable.DataItem {
                    override fun getUri() = android.net.Uri.parse("wear://probe-phone" + path)
                    override fun getData(): ByteArray = bytes
                    override fun setData(value: ByteArray?): com.google.android.gms.wearable.DataItem { bytes = value ?: byteArrayOf(); return this }
                    override fun getAssets(): MutableMap<String, com.google.android.gms.wearable.DataItemAsset> = mutableMapOf()
                    override fun freeze(): com.google.android.gms.wearable.DataItem = this
                    override fun isDataValid() = true
                }
                return JSONObject().put("accepted", dev.sade.wear.reminders.WatchReminders.consume(this, item))
            }
            "status" -> {
                val state = dev.sade.wear.reminders.WatchReminders.status(this)
                return JSONObject().put("key", state.occurrenceKey).put("acknowledged", state.acknowledged)
                    .put("urgent", state.urgent != null).put("alarm", state.alarm != null).put("pending", state.pendingAcknowledgement)
            }
            else -> error("Unknown probe")
        }
    }
}
