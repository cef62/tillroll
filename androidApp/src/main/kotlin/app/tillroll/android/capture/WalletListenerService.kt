package app.tillroll.android.capture

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.tillroll.android.AppData
import app.tillroll.capture.WalletNotification
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone

/**
 * Reads Google Wallet payment notifications into draft expenses (ADR 0005, 0080). The system binds it once the user
 * grants Notification access, and rebinds it after a reboot or an app update. Work runs in [AppData.scope], so a
 * payment being stored is not cancelled when the system unbinds the listener.
 */
class WalletListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        CaptureLog.append(this, "connected")
        // Notifications posted while the listener was down (reboot, update) are still in the shade: read them now.
        // Drafts are keyed by notification key and post time, so ones already captured are skipped.
        val active = runCatching { activeNotifications }.getOrNull().orEmpty().filter(::reads)
        AppData.scope.launch {
            Capture.process(applicationContext, null)
            active.forEach { Capture.process(applicationContext, it.toWallet()) }
        }
    }

    override fun onListenerDisconnected() {
        CaptureLog.append(this, "disconnected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!reads(sbn)) return
        val n = sbn.toWallet()
        AppData.scope.launch { Capture.process(applicationContext, n) }
    }

    // A rules file that does not load must not crash the listener on every notification: log it and read nothing.
    private fun reads(sbn: StatusBarNotification) =
        try {
            Capture.reads(this, sbn.packageName, sbn.notification.channelId)
        } catch (e: Exception) {
            CaptureLog.append(this, "rules-error", mapOf("error" to e.toString()))
            false
        }

    private fun StatusBarNotification.toWallet(): WalletNotification {
        val extras = notification.extras
        return WalletNotification(
            packageName = packageName,
            key = key,
            postTime = postTime,
            channel = notification.channelId,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            // Big text, when present, is the untruncated text.
            text =
                (
                    extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                        ?: extras.getCharSequence(Notification.EXTRA_TEXT)
                )?.toString(),
            // The zone now, not at a later retry: the payment's date is where the phone was when it paid.
            zone = TimeZone.currentSystemDefault().id,
        )
    }
}
