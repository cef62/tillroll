package app.tillroll.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.tillroll.reminders.Reminders
import app.tillroll.security.AndroidAppLock
import app.tillroll.shared.App

class MainActivity : ComponentActivity() {
    private val appLock by lazy { AndroidAppLock.get(this) }

    // Reminders are notifications, which need the user's permission from Android 13 on (ADR 0130). Denied: reminders
    // wait unsent and show once the user allows notifications, while their date is still ahead.
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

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
            App(appLock)
        }
        Reminders.start(this)
        if (savedInstanceState == null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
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
