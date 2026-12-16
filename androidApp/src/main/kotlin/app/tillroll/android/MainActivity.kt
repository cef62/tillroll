package app.tillroll.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import app.tillroll.reminders.Reminders
import app.tillroll.shared.App

class MainActivity : ComponentActivity() {
    // Reminders are notifications, which need the user's permission from Android 13 on (ADR 0130). Denied: reminders
    // wait unsent and show once the user allows notifications, while their date is still ahead.
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        // System bar icons follow the system dark setting, as the app theme does.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { App() }
        Reminders.start(this)
        if (savedInstanceState == null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
