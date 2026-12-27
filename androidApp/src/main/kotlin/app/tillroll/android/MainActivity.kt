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
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.tillroll.android.capture.NotificationAccess
import app.tillroll.reminders.Reminders
import app.tillroll.security.AndroidAppLock
import app.tillroll.shared.App
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.ui.AppSlots
import app.tillroll.shared.ui.screens.CaptureUi
import app.tillroll.spending.ui.ExpenseDetailRoute
import app.tillroll.spending.ui.ExpensesRoute
import app.tillroll.spending.ui.LimitsRoute
import app.tillroll.spending.ui.OverviewRoute
import app.tillroll.tripexport.clearTripExportFiles
import app.tillroll.tripexport.clearTripExportFilesOncePerProcess
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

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
            // The store opens once the app is unlocked (ADR 0150), and again whenever it is unavailable (a failed
            // restore, a Keystore hiccup), every few seconds until it opens or its key turns out lost.
            LaunchedEffect(state.locked) {
                if (state.locked) return@LaunchedEffect
                while (true) {
                    if (AppData.open(applicationContext) is StoreState.Unavailable) {
                        delay(STORE_RETRY_MS)
                    } else {
                        AppData.state.first { it is StoreState.Unavailable }
                    }
                }
            }
            val store by AppData.state.collectAsState()
            // Null until the store opens; until then the capture screen says payments cannot be saved.
            val drafts by produceState<List<Expense>?>(null, store) {
                value = null
                val ready = store as? StoreState.Ready ?: return@produceState
                ready.store.expenses
                    .observeDrafts()
                    .collect { value = it.take(RECENT_DRAFTS) }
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
                slots,
            )
        }
        Reminders.start(this)
        // The last trip export's plain files (ADR 0170): a fresh start means no share is still reading them, and a new
        // process (also one restoring this activity after process death) means the share that read them has ended.
        // On the main thread, before any screen draws: a background job could run after a new export and delete it
        // while the screen still offers Share. It removes at most one CSV and one zip, so it costs well under a frame.
        if (savedInstanceState == null) {
            clearTripExportFiles(applicationContext)
        } else {
            clearTripExportFilesOncePerProcess(applicationContext)
        }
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

        fun today() = Clock.System.todayIn(TimeZone.currentSystemDefault())

        /**
         * The feature screens on the real store. Every screen that needs the store draws through [WithStore]; writes
         * that must outlive a screen run in [AppData.scope].
         */
        val slots =
            AppSlots(
                overview = {
                    WithStore("Overview") { s -> OverviewRoute(today(), s.expenses, s.categories, s.budgets) }
                },
                expenses = { onOpen, onAdd, onScan ->
                    WithStore("Expenses") { s ->
                        ExpensesRoute(today(), s.expenses, s.categories, { onOpen(it.value) }, onAdd, onScan)
                    }
                },
                budgets = {
                    WithStore("Budgets") { s ->
                        LimitsRoute(today(), s.expenses, s.categories, s.budgets, AppData.scope)
                    }
                },
                expenseDetail = { id, onEdit, onClose ->
                    WithStore("Expense", onClose) { s ->
                        ExpenseDetailRoute(
                            ExpenseId(id),
                            s.expenses,
                            s.attachments,
                            s.categories,
                            s.accounts,
                            AppData.scope,
                            AttachmentRenderer(LocalContext.current.cacheDir),
                            onEdit,
                            onClose,
                        )
                    }
                },
                editExpense = { id, onClose -> ExpenseFormEntry(id, onClose) },
                scan = { ScanEntry(it) },
                backup = { BackupEntry(it) },
                tripExport = { TripExportEntry(it) },
            )
    }
}
