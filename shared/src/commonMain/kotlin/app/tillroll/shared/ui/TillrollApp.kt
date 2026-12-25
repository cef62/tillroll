package app.tillroll.shared.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import app.tillroll.shared.ui.components.TillrollIcons
import app.tillroll.shared.ui.lock.AppLock
import app.tillroll.shared.ui.lock.FixedAppLock
import app.tillroll.shared.ui.navigation.Navigator
import app.tillroll.shared.ui.navigation.Route
import app.tillroll.shared.ui.navigation.Tab
import app.tillroll.shared.ui.screens.AppLockScreen
import app.tillroll.shared.ui.screens.BackupScreen
import app.tillroll.shared.ui.screens.BackupUi
import app.tillroll.shared.ui.screens.BudgetsScreen
import app.tillroll.shared.ui.screens.CaptureScreen
import app.tillroll.shared.ui.screens.CaptureUi
import app.tillroll.shared.ui.screens.EditExpenseScreen
import app.tillroll.shared.ui.screens.ExpenseDetailScreen
import app.tillroll.shared.ui.screens.ExpensesScreen
import app.tillroll.shared.ui.screens.OverviewScreen
import app.tillroll.shared.ui.screens.ScanScreen
import app.tillroll.shared.ui.screens.SettingsScreen
import app.tillroll.shared.ui.screens.TripExportPlaceholder
import app.tillroll.shared.update.AppUpdates

/**
 * The feature screens that live in modules above :shared (scan, spending, backup) or need the platform's store, so
 * the platform fills them in (ADR 0090, 0150). A null slot shows the shell's placeholder, which keeps the shell
 * testable alone. Expense ids are [app.tillroll.shared.domain.ExpenseId] values, as the routes carry them.
 */
@Immutable
data class AppSlots(
    val overview: (@Composable () -> Unit)? = null,
    val expenses: (@Composable (onOpen: (expenseId: String) -> Unit, onAdd: () -> Unit, onScan: () -> Unit) -> Unit)? =
        null,
    val budgets: (@Composable () -> Unit)? = null,
    val expenseDetail: (@Composable (expenseId: String, onEdit: () -> Unit, onClose: () -> Unit) -> Unit)? = null,
    /** Adds an expense when the id is null, edits it otherwise (the shared expense form, lane Z2). */
    val editExpense: (@Composable (expenseId: String?, onClose: () -> Unit) -> Unit)? = null,
    val scan: (@Composable (onClose: () -> Unit) -> Unit)? = null,
    val backup: (@Composable (onClose: () -> Unit) -> Unit)? = null,
    /** Trip export (ADR 0170). */
    val tripExport: (@Composable (onClose: () -> Unit) -> Unit)? = null,
)

/**
 * The app shell: the navigation graph and, on top-level screens, the navigation bar. Each screen draws its own top
 * app bar, so this outer scaffold takes no window insets of its own. [capture] is the platform's Google Pay capture
 * state (ADR 0080); [slots] the feature screens.
 */
@Composable
fun TillrollApp(
    navigator: Navigator,
    appLock: AppLock = FixedAppLock(),
    capture: CaptureUi = CaptureUi(),
    updates: AppUpdates = AppUpdates.Fixed(appVersion = "0.0.1"),
    slots: AppSlots = AppSlots(),
) {
    val lockState by appLock.state.collectAsState()
    val update by updates.state.collectAsState()
    val rulesVersion by updates.rulesVersion.collectAsState()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (Tab.of(navigator.current) !=
                null
            ) {
                TillrollNavigationBar(navigator.currentTab, navigator::select)
            }
        },
    ) { padding ->
        NavDisplay(
            backStack = navigator.backStack,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            onBack = { navigator.back() },
            entryProvider =
                entryProvider {
                    entry<Route.Overview> {
                        val slot = slots.overview
                        if (slot != null) slot() else OverviewScreen()
                    }
                    entry<Route.Expenses> {
                        val onOpen = { id: String -> navigator.open(Route.ExpenseDetail(id)) }
                        val onAdd = { navigator.open(Route.EditExpense()) }
                        val onScan = { navigator.open(Route.Scan) }
                        val slot = slots.expenses
                        if (slot != null) slot(onOpen, onAdd, onScan) else ExpensesScreen(onAdd, onScan)
                    }
                    entry<Route.Budgets> {
                        val slot = slots.budgets
                        if (slot != null) slot() else BudgetsScreen()
                    }
                    entry<Route.Settings> {
                        SettingsScreen(
                            onGooglePayCapture = { navigator.open(Route.NotificationAccess) },
                            appLockOn = lockState.enabled,
                            onAppLock = { navigator.open(Route.AppLock) },
                            onBackup = { navigator.open(Route.Backup) },
                            onTripExport = { navigator.open(Route.TripExport) },
                            appVersion = updates.appVersion,
                            update = update,
                            rulesVersion = rulesVersion,
                            onCheckUpdate = updates::check,
                            onInstallUpdate = updates::install,
                        )
                    }
                    // Back buttons pop only their own screen (see Navigator.backFrom).
                    entry<Route.ExpenseDetail> { route ->
                        val onClose: () -> Unit = { navigator.backFrom(route) }
                        val onEdit = { navigator.open(Route.EditExpense(route.expenseId)) }
                        val slot = slots.expenseDetail
                        if (slot != null) slot(route.expenseId, onEdit, onClose) else ExpenseDetailScreen(onClose)
                    }
                    entry<Route.EditExpense> { route ->
                        val onClose: () -> Unit = { navigator.backFrom(route) }
                        val slot = slots.editExpense
                        if (slot != null) {
                            slot(route.expenseId, onClose)
                        } else {
                            EditExpenseScreen(route.expenseId == null, onClose)
                        }
                    }
                    entry<Route.Scan> { route ->
                        val onClose: () -> Unit = { navigator.backFrom(route) }
                        val slot = slots.scan
                        if (slot != null) slot(onClose) else ScanScreen(onClose)
                    }
                    entry<Route.Backup> { route ->
                        val onClose: () -> Unit = { navigator.backFrom(route) }
                        val slot = slots.backup
                        if (slot != null) slot(onClose) else BackupScreen(BackupUi(), onBack = onClose)
                    }
                    entry<Route.TripExport> { route ->
                        val onClose: () -> Unit = { navigator.backFrom(route) }
                        val slot = slots.tripExport
                        if (slot != null) slot(onClose) else TripExportPlaceholder(onClose)
                    }
                    entry<Route.NotificationAccess> {
                        CaptureScreen(
                            capture,
                            onDraft = { draft -> navigator.open(Route.ExpenseDetail(draft.id.value)) },
                        ) { navigator.backFrom(it) }
                    }
                    entry<Route.AppLock> { AppLockScreen(appLock) { navigator.backFrom(it) } }
                },
        )
    }
}

@Composable
private fun TillrollNavigationBar(
    selected: Tab,
    onSelect: (Tab) -> Unit,
) {
    NavigationBar {
        Tab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                // The label is the accessible name; the icon is decoration.
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(tab.label) },
            )
        }
    }
}

private val Tab.label: String
    get() =
        when (this) {
            Tab.Overview -> Strings.OVERVIEW
            Tab.Expenses -> Strings.EXPENSES
            Tab.Budgets -> Strings.BUDGETS
            Tab.Settings -> Strings.SETTINGS
        }

private val Tab.icon
    get() =
        when (this) {
            Tab.Overview -> TillrollIcons.Overview
            Tab.Expenses -> TillrollIcons.Expenses
            Tab.Budgets -> TillrollIcons.Budgets
            Tab.Settings -> TillrollIcons.Settings
        }
