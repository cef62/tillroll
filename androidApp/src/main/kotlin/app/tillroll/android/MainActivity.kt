package app.tillroll.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.tillroll.android.capture.NotificationAccess
import app.tillroll.data.TillrollData
import app.tillroll.reminders.Reminders
import app.tillroll.security.AndroidAppLock
import app.tillroll.shared.App
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.ui.screens.CaptureUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val appLock by lazy { AndroidAppLock.get(this) }

    // Re-read on every resume: the user grants access in system Settings and comes back.
    private var accessGranted by mutableStateOf(false)

    // Reminders are notifications, which need the user's permission from Android 13 on (ADR 0130). Denied: reminders
    // wait unsent and show once the user allows notifications, while their date is still ahead.
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        // System bar icons follow the system dark setting, as the app theme does.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val updates = Updates.get(this)
        // The installer's confirmation dialog opens only while the app is in the foreground (ADR 0140).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                updates.pendingConfirm.filterNotNull().collect {
                    updates.pendingConfirm.value = null
                    startActivity(it)
                }
            }
        }
        appLock.attach(this)
        setContent {
            val state by appLock.state.collectAsState()
            // With the lock on, the recent-apps thumbnail must not show what the lock hides (Android 13+).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                LaunchedEffect(state.enabled) { setRecentsScreenshotEnabled(!state.enabled) }
            }
            // Null until the store opens. A failed open is retried, so drafts show once the store is ready (e.g. the
            // listener opened it meanwhile); until then the capture screen says payments cannot be saved.
            val drafts by produceState<List<Expense>?>(null) {
                while (true) {
                    val opened = withContext(Dispatchers.IO) { AppData.open(applicationContext) }
                    if (opened is TillrollData.Opened.Ready) {
                        opened.data.expenses
                            .observeDrafts()
                            .collect { value = it.take(RECENT_DRAFTS) }
                    }
                    delay(STORE_RETRY_MS)
                }
            }
            App(
                appLock,
                CaptureUi(
                    granted = accessGranted,
                    drafts = drafts.orEmpty(),
                    storeReady = drafts != null,
                    onGrant = { open(NotificationAccess.settingsIntent(this)) },
                    onAppInfo = { open(NotificationAccess.appInfoIntent(this)) },
                ),
                updates,
                scan = { ScanEntry(it) },
            )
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
        const val STORE_RETRY_MS = 5_000L
    }
}
