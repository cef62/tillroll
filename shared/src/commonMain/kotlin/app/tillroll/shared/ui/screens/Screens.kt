package app.tillroll.shared.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.tillroll.shared.ui.Strings
import app.tillroll.shared.ui.components.EmptyState
import app.tillroll.shared.ui.components.NavigationRow
import app.tillroll.shared.ui.components.ScreenScaffold
import app.tillroll.shared.ui.components.SectionHeader
import app.tillroll.shared.ui.components.TillrollIcons
import app.tillroll.shared.update.UpdateState

// Empty screens: the feature lanes of Phase 2 fill them. Screens take callbacks, never the navigator, so each one
// can be shown and tested alone.

@Composable
fun OverviewScreen() {
    ScreenScaffold(Strings.OVERVIEW) { padding ->
        EmptyState(
            TillrollIcons.Overview,
            Strings.OVERVIEW_EMPTY_TITLE,
            Strings.OVERVIEW_EMPTY_BODY,
            Modifier.padding(padding),
        )
    }
}

@Composable
fun ExpensesScreen(
    onAdd: () -> Unit,
    onScan: () -> Unit,
) {
    ScreenScaffold(
        Strings.EXPENSES,
        actions = {
            IconButton(onClick = onScan) { Icon(TillrollIcons.Scan, contentDescription = Strings.SCAN_RECEIPT) }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                // Material clears the text's semantics (it hides when collapsed), so the icon carries the label.
                icon = { Icon(TillrollIcons.Add, contentDescription = Strings.ADD_EXPENSE) },
                text = { Text(Strings.ADD_EXPENSE) },
            )
        },
    ) { padding ->
        EmptyState(
            TillrollIcons.Expenses,
            Strings.EXPENSES_EMPTY_TITLE,
            Strings.EXPENSES_EMPTY_BODY,
            Modifier.padding(padding),
        )
    }
}

@Composable
fun BudgetsScreen() {
    ScreenScaffold(Strings.BUDGETS) { padding ->
        EmptyState(
            TillrollIcons.Budgets,
            Strings.BUDGETS_EMPTY_TITLE,
            Strings.BUDGETS_EMPTY_BODY,
            Modifier.padding(padding),
        )
    }
}

// onGooglePayCapture stays last, so existing `SettingsScreen { }` calls keep compiling.
@Composable
fun SettingsScreen(
    appLockOn: Boolean = false,
    onAppLock: () -> Unit = {},
    appVersion: String = "",
    update: UpdateState = UpdateState.Idle,
    rulesVersion: Int = 1,
    onCheckUpdate: () -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    onBackup: () -> Unit = {},
    onTripExport: () -> Unit = {},
    onGooglePayCapture: () -> Unit,
) {
    ScreenScaffold(Strings.SETTINGS) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            SectionHeader(Strings.SETTINGS_CAPTURE)
            NavigationRow(
                Strings.GOOGLE_PAY_CAPTURE,
                Strings.GOOGLE_PAY_CAPTURE_BODY,
                TillrollIcons.Notifications,
                onClick = onGooglePayCapture,
            )
            SectionHeader(Strings.SETTINGS_EXPORT)
            NavigationRow(
                Strings.TRIP_EXPORT,
                Strings.TRIP_EXPORT_BODY,
                TillrollIcons.Expenses,
                onClick = onTripExport,
            )
            SectionHeader(Strings.SETTINGS_SECURITY)
            NavigationRow(
                Strings.APP_LOCK,
                if (appLockOn) Strings.APP_LOCK_ON else Strings.APP_LOCK_OFF,
                TillrollIcons.Lock,
                onClick = onAppLock,
            )
            SectionHeader(Strings.SETTINGS_BACKUP)
            NavigationRow(Strings.BACKUP, Strings.BACKUP_ROW_BODY, TillrollIcons.Folder, onClick = onBackup)
            // Network is used only when the user taps this row (ADR 0140).
            SectionHeader(Strings.SETTINGS_UPDATES)
            NavigationRow(
                Strings.APP_UPDATES,
                Strings.updateStatus(appVersion, update),
                TillrollIcons.Update,
                onClick = if (update is UpdateState.Available) onInstallUpdate else onCheckUpdate,
            )
            ListItem(
                headlineContent = { Text(Strings.PARSING_RULES) },
                supportingContent = { Text(Strings.rulesStatus(rulesVersion)) },
            )
        }
    }
}

@Composable
fun ExpenseDetailScreen(onBack: () -> Unit) =
    PlaceholderScreen(Strings.EXPENSE, TillrollIcons.Expenses, Strings.EXPENSE_DETAIL_BODY, onBack)

@Composable
fun EditExpenseScreen(
    isNew: Boolean,
    onBack: () -> Unit,
) = PlaceholderScreen(
    if (isNew) Strings.ADD_EXPENSE else Strings.EDIT_EXPENSE,
    TillrollIcons.Add,
    Strings.EDIT_EXPENSE_BODY,
    onBack,
)

@Composable
fun ScanScreen(onBack: () -> Unit) =
    PlaceholderScreen(Strings.SCAN_RECEIPT, TillrollIcons.Scan, Strings.SCAN_BODY, onBack)

/** Trip export placeholder; the Android app passes the real screen in (ADR 0170). */
@Composable
fun TripExportPlaceholder(onBack: () -> Unit) =
    PlaceholderScreen(Strings.TRIP_EXPORT, TillrollIcons.Expenses, Strings.TRIP_EXPORT_BODY, onBack)

@Composable
private fun PlaceholderScreen(
    title: String,
    icon: ImageVector,
    body: String,
    onBack: () -> Unit,
) {
    ScreenScaffold(title, onBack = onBack) { padding ->
        EmptyState(icon, Strings.NOT_BUILT_TITLE, body, Modifier.padding(padding))
    }
}

/** Why a screen that needs the store cannot show it yet (ADR 0150). */
enum class DataProblem { OPENING, KEY_LOST, UNAVAILABLE }

/** What a screen shows in place of its content while the store opens, or when it cannot be opened. */
@Composable
fun DataProblemScreen(
    title: String,
    problem: DataProblem,
    onBack: (() -> Unit)? = null,
) {
    ScreenScaffold(title, onBack = onBack) { padding ->
        when (problem) {
            DataProblem.OPENING ->
                Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.semantics { contentDescription = Strings.DATA_OPENING })
                }
            DataProblem.KEY_LOST ->
                EmptyState(
                    TillrollIcons.Lock,
                    Strings.DATA_KEY_LOST_TITLE,
                    Strings.DATA_KEY_LOST_BODY,
                    Modifier.padding(padding),
                )
            DataProblem.UNAVAILABLE ->
                EmptyState(
                    TillrollIcons.Lock,
                    Strings.DATA_KEY_LOST_TITLE,
                    Strings.DATA_UNAVAILABLE_BODY,
                    Modifier.padding(padding),
                )
        }
    }
}
