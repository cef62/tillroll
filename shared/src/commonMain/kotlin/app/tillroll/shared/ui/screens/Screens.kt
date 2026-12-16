package app.tillroll.shared.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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

@Composable
fun SettingsScreen(
    onGooglePayCapture: () -> Unit,
    appVersion: String,
    update: UpdateState,
    rulesVersion: Int,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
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

@Composable
fun NotificationAccessScreen(onBack: () -> Unit) =
    PlaceholderScreen(Strings.GOOGLE_PAY_CAPTURE, TillrollIcons.Notifications, Strings.NOTIFICATION_ACCESS_BODY, onBack)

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
