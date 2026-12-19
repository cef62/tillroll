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
import app.tillroll.shared.ui.screens.BudgetsScreen
import app.tillroll.shared.ui.screens.CaptureScreen
import app.tillroll.shared.ui.screens.CaptureUi
import app.tillroll.shared.ui.screens.EditExpenseScreen
import app.tillroll.shared.ui.screens.ExpenseDetailScreen
import app.tillroll.shared.ui.screens.ExpensesScreen
import app.tillroll.shared.ui.screens.OverviewScreen
import app.tillroll.shared.ui.screens.ScanScreen
import app.tillroll.shared.ui.screens.SettingsScreen
import app.tillroll.shared.update.AppUpdates

/**
 * The app shell: the navigation graph and, on top-level screens, the navigation bar. Each screen draws its own top
 * app bar, so this outer scaffold takes no window insets of its own. [capture] is the platform's Google Pay capture
 * state (ADR 0080).
 *
 * [scan] draws the scan flow; its feature module lives above :shared, so the Android app passes it in (step 2B).
 * The default is the empty placeholder.
 */
@Composable
fun TillrollApp(
    navigator: Navigator,
    appLock: AppLock = FixedAppLock(),
    capture: CaptureUi = CaptureUi(),
    updates: AppUpdates = AppUpdates.Fixed(appVersion = "0.0.1"),
    scan: @Composable (onClose: () -> Unit) -> Unit = { ScanScreen(it) },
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
                    entry<Route.Overview> { OverviewScreen() }
                    entry<Route.Expenses> {
                        ExpensesScreen(
                            onAdd = { navigator.open(Route.EditExpense()) },
                            onScan = { navigator.open(Route.Scan) },
                        )
                    }
                    entry<Route.Budgets> { BudgetsScreen() }
                    entry<Route.Settings> {
                        SettingsScreen(
                            onGooglePayCapture = { navigator.open(Route.NotificationAccess) },
                            appLockOn = lockState.enabled,
                            onAppLock = { navigator.open(Route.AppLock) },
                            appVersion = updates.appVersion,
                            update = update,
                            rulesVersion = rulesVersion,
                            onCheckUpdate = updates::check,
                            onInstallUpdate = updates::install,
                        )
                    }
                    // Back buttons pop only their own screen (see Navigator.backFrom).
                    entry<Route.ExpenseDetail> { ExpenseDetailScreen { navigator.backFrom(it) } }
                    entry<Route.EditExpense> {
                        EditExpenseScreen(
                            isNew = it.expenseId == null,
                        ) { navigator.backFrom(it) }
                    }
                    entry<Route.Scan> { route -> scan { navigator.backFrom(route) } }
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
