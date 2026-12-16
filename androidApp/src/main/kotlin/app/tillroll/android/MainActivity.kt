package app.tillroll.android

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.tillroll.security.AndroidAppLock
import app.tillroll.shared.App

class MainActivity : ComponentActivity() {
    private val appLock by lazy { AndroidAppLock.get(this) }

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
            App(appLock, scan = { ScanEntry(it) })
        }
    }

    // Auto-lock (ADR 0110): the 30 s count starts when the activity stops (home, app switch, screen off).
    override fun onStart() {
        super.onStart()
        appLock.onStart()
    }

    override fun onStop() {
        appLock.onStop()
        super.onStop()
    }
}
