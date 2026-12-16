package app.tillroll.android

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import app.tillroll.android.capture.NotificationAccess
import app.tillroll.data.TillrollData
import app.tillroll.security.AndroidAppLock
import app.tillroll.shared.App
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.ui.screens.CaptureUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val appLock by lazy { AndroidAppLock.get(this) }

    // Re-read on every resume: the user grants access in system Settings and comes back.
    private var accessGranted by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        // System bar icons follow the system dark setting, as the app theme does.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        appLock.attach(this)
        setContent {
            val state by appLock.state.collectAsState()
            // With the lock on, the recent-apps thumbnail must not show what the lock hides (Android 13+).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                LaunchedEffect(state.enabled) { setRecentsScreenshotEnabled(!state.enabled) }
            }
            val drafts by produceState(emptyList<Expense>()) {
                val opened = withContext(Dispatchers.IO) { AppData.open(applicationContext) }
                (opened as? TillrollData.Opened.Ready)?.data?.expenses?.observeDrafts()?.collect {
                    value = it.take(RECENT_DRAFTS)
                }
            }
            App(
                appLock,
                CaptureUi(
                    granted = accessGranted,
                    drafts = drafts,
                    onGrant = { open(NotificationAccess.settingsIntent(this)) },
                    onAppInfo = { open(NotificationAccess.appInfoIntent(this)) },
                ),
            )
        }
    }

    // Auto-lock (ADR 0110): the 30 s count starts when the activity stops (home, app switch, screen off).
    override fun onStart() {
        super.onStart()
        appLock.onStart()
    }

    override fun onResume() {
        super.onResume()
        accessGranted = NotificationAccess.isGranted(this)
    }

    override fun onStop() {
        appLock.onStop()
        super.onStop()
    }

    // Some vendors drop the per-app listener screen; the list of all listeners always exists.
    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private companion object {
        const val RECENT_DRAFTS = 20
    }
}
