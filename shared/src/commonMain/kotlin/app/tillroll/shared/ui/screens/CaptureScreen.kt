package app.tillroll.shared.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.ui.Strings
import app.tillroll.shared.ui.components.ExpenseRow
import app.tillroll.shared.ui.components.ScreenScaffold
import app.tillroll.shared.ui.components.SectionHeader

/**
 * What the Google Pay capture screen shows, filled by the platform (ADR 0080): whether Notification access is on,
 * the latest drafts, and the system screens that grant access. The default is a platform without capture (previews,
 * tests, iOS later).
 */
@Immutable
data class CaptureUi(
    val granted: Boolean = false,
    val drafts: List<Expense> = emptyList(),
    /** False while the encrypted store does not open: captured payments then wait on the phone, unsaved. */
    val storeReady: Boolean = true,
    val onGrant: () -> Unit = {},
    val onAppInfo: () -> Unit = {},
)

/** Explains Google Pay capture, asks for Notification access (with the restricted-settings path), lists drafts. */
@Composable
fun CaptureScreen(
    state: CaptureUi,
    onDraft: (Expense) -> Unit,
    onBack: () -> Unit,
) {
    ScreenScaffold(Strings.GOOGLE_PAY_CAPTURE, onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            Card(Modifier.fillMaxWidth().padding(16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (state.granted) Strings.CAPTURE_ON else Strings.CAPTURE_OFF,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(Strings.CAPTURE_WHAT, style = MaterialTheme.typography.bodyMedium)
                    if (state.granted) {
                        OutlinedButton(onClick = state.onGrant) { Text(Strings.CAPTURE_MANAGE) }
                    } else {
                        Button(onClick = state.onGrant) { Text(Strings.CAPTURE_TURN_ON) }
                    }
                }
            }
            if (!state.granted) {
                SectionHeader(Strings.CAPTURE_RESTRICTED_TITLE)
                Text(
                    Strings.CAPTURE_RESTRICTED_STEPS,
                    Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(state.onAppInfo, Modifier.padding(16.dp)) { Text(Strings.CAPTURE_APP_INFO) }
            }
            SectionHeader(Strings.CAPTURE_DRAFTS)
            if (!state.storeReady) {
                Text(
                    Strings.CAPTURE_STORE_UNAVAILABLE,
                    Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (state.storeReady && state.drafts.isEmpty()) {
                Text(
                    Strings.CAPTURE_NO_DRAFTS,
                    Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            state.drafts.forEach { draft ->
                // ponytail: plain "EUR 33.50" until the money formatter of the dashboard lane lands.
                ExpenseRow(
                    draft.merchant,
                    draft.occurrence.date.toString(),
                    draft.amount.toString(),
                    { onDraft(draft) },
                )
            }
        }
    }
}
