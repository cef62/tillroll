package app.tillroll.android

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Spike 1A: appends every Google Wallet notification to a local JSON-lines file, to learn its formats (ADR 0030).
 * The log holds raw payment data: it stays in app-private storage and must never be committed.
 * Read it with `adb exec-out run-as app.tillroll cat files/wallet-log.jsonl`.
 */
class WalletListener : NotificationListenerService() {
    override fun onListenerConnected() {
        log(this, JSONObject().put("event", "connected").put("at", System.currentTimeMillis()))
        // Catch Wallet notifications posted while the listener was down (after a reboot or an update).
        runCatching { activeNotifications }.getOrNull()?.forEach { onNotificationPosted(it, "active") }
    }

    override fun onListenerDisconnected() {
        log(this, JSONObject().put("event", "disconnected").put("at", System.currentTimeMillis()))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = onNotificationPosted(sbn, "posted")

    private fun onNotificationPosted(
        sbn: StatusBarNotification,
        event: String,
    ) {
        if (sbn.packageName !in SOURCES) return
        val n = sbn.notification
        val x = n.extras
        val lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        log(
            this,
            JSONObject()
                .put("event", event)
                .put("at", System.currentTimeMillis())
                .put("postTime", sbn.postTime)
                .put("package", sbn.packageName)
                .put("key", sbn.key)
                .put("channel", n.channelId)
                .put("category", n.category)
                .put("title", x.getCharSequence(Notification.EXTRA_TITLE)?.toString())
                .put("text", x.getCharSequence(Notification.EXTRA_TEXT)?.toString())
                .put("bigText", x.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
                .put("subText", x.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())
                .put("infoText", x.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString())
                .put("lines", lines?.let { JSONArray(it.map(CharSequence::toString)) }),
        )
    }

    companion object {
        // Google Wallet only. The 7-day log showed no payment from Play services, only Cast, contacts sync (with the
        // account email) and Google Pay verification prompts (ADR 0030).
        val SOURCES = setOf("com.google.android.apps.walletnfcrel")

        fun logFile(context: Context) = File(context.filesDir, "wallet-log.jsonl")

        @Synchronized
        fun log(
            context: Context,
            entry: JSONObject,
        ) = logFile(context).appendText(entry.toString() + "\n")
    }
}
