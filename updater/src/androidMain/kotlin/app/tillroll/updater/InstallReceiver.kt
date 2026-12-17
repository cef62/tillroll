package app.tillroll.updater

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build

/** Result of a PackageInstaller session from [AppUpdater]. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val updater = AppUpdater.current() ?: return
        // A late result from a session abandoned by a retry must not touch the current try.
        if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -2) != updater.session) return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            // The system's confirmation dialog: MainActivity starts it when it is in the foreground.
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                updater.pendingConfirm.value = confirmIntent(intent)
            // The new version replaces this process; nothing to do.
            PackageInstaller.STATUS_SUCCESS -> Unit
            else ->
                updater.installFailed(
                    "$status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}",
                )
        }
    }

    @Suppress("DEPRECATION")
    private fun confirmIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
}
