package app.tillroll.android

import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.tillroll.shared.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // The UI is light-only until the design system lands (2.0b): keep dark status-bar icons.
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
    }

    // Re-read on resume: the user comes back from the notification access screen.
    override fun onResume() {
        super.onResume()
        val granted = hasNotificationAccess()
        val logged = WalletListener.logFile(this).takeIf { it.exists() }?.useLines { it.count() } ?: 0
        setContent {
            App(
                notice = "Notification access: ${if (granted) "granted" else "not granted"}\nLog lines: $logged",
                actionLabel = if (granted) null else "Grant notification access",
                onAction = ::openListenerSettings,
            )
        }
    }

    private fun hasNotificationAccess() =
        Settings.Secure
            .getString(contentResolver, "enabled_notification_listeners")
            .orEmpty()
            .contains(ComponentName(this, WalletListener::class.java).flattenToString())

    private fun openListenerSettings() {
        val intent =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(this, WalletListener::class.java).flattenToString(),
                )
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
        startActivity(intent)
    }
}
