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
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            // The system's confirmation dialog. The user just tapped "install", so the app is in the foreground and
            // may start it.
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                confirmIntent(intent)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            // The new version replaces this process; nothing to do.
            PackageInstaller.STATUS_SUCCESS -> Unit
            else ->
                AppUpdater.current()?.installFailed(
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
