package app.tillroll.android.capture

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** Notification access for [WalletListenerService]: whether it is granted, and the system screens that grant it. */
object NotificationAccess {
    private fun component(context: Context) = ComponentName(context, WalletListenerService::class.java)

    fun isGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            context
                .getSystemService(
                    NotificationManager::class.java,
                ).isNotificationListenerAccessGranted(component(context))
        } else {
            Settings.Secure
                .getString(context.contentResolver, "enabled_notification_listeners")
                .orEmpty()
                .split(':')
                .any { ComponentName.unflattenFromString(it) == component(context) }
        }

    /** The switch for this app alone on Android 11+, else the list of every listener. */
    fun settingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }

    /** App info, whose ⋮ menu has "Allow restricted settings" for sideloaded apps on Android 13+. */
    fun appInfoIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
}
