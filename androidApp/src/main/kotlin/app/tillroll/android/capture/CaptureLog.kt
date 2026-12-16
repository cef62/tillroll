package app.tillroll.android.capture

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * A local diagnostic log of the listener (ADR 0080): connects, disconnects, Wallet notifications no template read,
 * and store failures. It holds notification text, so it stays in app-private storage and is never exported or
 * committed. Read it on a debug build with `adb exec-out run-as app.tillroll.debug cat files/capture-log.jsonl`.
 */
internal object CaptureLog {
    // ponytail: trims by size on write; at ~200 bytes a line that is about the last 1000 events.
    private const val MAX_BYTES = 256 * 1024

    fun file(context: Context) = File(context.filesDir, "capture-log.jsonl")

    /** Best effort: a full disk must not crash the listener or stop a payment from being queued. */
    @Synchronized
    fun append(
        context: Context,
        event: String,
        fields: Map<String, Any?> = emptyMap(),
    ) {
        try {
            val f = file(context)
            val entry = JSONObject(fields).put("event", event).put("at", System.currentTimeMillis())
            f.appendText(entry.toString() + "\n")
            if (f.length() > MAX_BYTES) {
                val lines = f.readLines()
                f.writeText(lines.drop(lines.size / 2).joinToString("\n", postfix = "\n"))
            }
        } catch (e: IOException) {
            Log.w("Tillroll", "capture log not written: $event", e)
        }
    }
}
