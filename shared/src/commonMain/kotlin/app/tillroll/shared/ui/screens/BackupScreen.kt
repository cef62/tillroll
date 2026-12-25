package app.tillroll.shared.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tillroll.shared.ui.Strings
import app.tillroll.shared.ui.components.NavigationRow
import app.tillroll.shared.ui.components.ScreenScaffold
import app.tillroll.shared.ui.components.SectionHeader
import app.tillroll.shared.ui.components.TillrollIcons

/** What the backup screen shows (ADR 0120, 0150). The platform fills it from the picked folder and the store. */
data class BackupUi(
    /** The picked folder's name; null until the user picks one. */
    val folder: String? = null,
    /** The store is open, so it can be exported. False while it opens, and when its key is lost. */
    val canExport: Boolean = false,
    /** The store's key is lost (ADR 0040): restore is the only way back. */
    val keyLost: Boolean = false,
    /** A restore erased the old store but did not finish. */
    val restorePending: Boolean = false,
    val busy: Busy? = null,
    val result: BackupResult? = null,
) {
    enum class Busy { PICKING, EXPORTING, RESTORING }
}

/** The outcome of the last export or restore, shown until the next one. */
sealed interface BackupResult {
    data class Exported(
        val expenses: Int,
        val problems: List<String>,
    ) : BackupResult

    data class Restored(
        val expenses: Int,
        val problems: List<String>,
    ) : BackupResult

    /** The folder holds no export, or only files that could not be used ([problems]): nothing was erased. */
    data class NothingToRestore(
        val problems: List<String> = emptyList(),
    ) : BackupResult

    data class Failed(
        val reason: String,
    ) : BackupResult
}

/**
 * Backup in Settings: pick a folder, export to it, or erase this phone's data and restore from it. Restore asks first,
 * because it cannot be undone.
 */
@Composable
fun BackupScreen(
    state: BackupUi,
    onPickFolder: () -> Unit = {},
    onExport: () -> Unit = {},
    onRestore: () -> Unit = {},
    onBack: () -> Unit,
) {
    var confirmRestore by remember { mutableStateOf(false) }
    val idle = state.busy == null
    ScreenScaffold(Strings.BACKUP, onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            if (state.busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                state.keyLost -> Notice(Strings.BACKUP_KEY_LOST, error = true)
                state.restorePending -> Notice(Strings.BACKUP_RESTORE_PENDING, error = true)
            }
            Text(
                Strings.BACKUP_WHAT,
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            NavigationRow(
                Strings.BACKUP_FOLDER,
                state.folder ?: Strings.BACKUP_NO_FOLDER,
                TillrollIcons.Folder,
                onClick = { if (idle) onPickFolder() },
            )
            SectionHeader(Strings.BACKUP_ACTIONS)
            Action(
                if (state.busy == BackupUi.Busy.EXPORTING) Strings.EXPORTING else Strings.EXPORT_NOW,
                when {
                    state.folder == null -> Strings.PICK_FOLDER_FIRST
                    !state.canExport -> Strings.EXPORT_UNAVAILABLE
                    else -> Strings.EXPORT_NOW_BODY
                },
                enabled = idle && state.folder != null && state.canExport,
                onClick = onExport,
            )
            Action(
                if (state.busy == BackupUi.Busy.RESTORING) Strings.RESTORING else Strings.RESTORE,
                if (state.folder == null) Strings.PICK_FOLDER_FIRST else Strings.RESTORE_BODY,
                enabled = idle && state.folder != null,
                onClick = { confirmRestore = true },
            )
            state.result?.let { Notice(Strings.backupResult(it), error = it is BackupResult.Failed) }
        }
    }
    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text(Strings.RESTORE_CONFIRM_TITLE) },
            text = { Text(Strings.restoreConfirm(state.folder.orEmpty(), state.keyLost)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = false
                    onRestore()
                }) { Text(Strings.RESTORE_CONFIRM) }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text(Strings.CANCEL) } },
        )
    }
}

/**
 * A row that runs [onClick]. While it cannot run, [body] says why: greyed-out text would fail the contrast check
 * and say nothing about what is missing.
 */
@Composable
private fun Action(
    title: String,
    body: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
        supportingContent = { Text(body) },
    )
}

@Composable
private fun Notice(
    text: String,
    error: Boolean,
) {
    val colors =
        if (error) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        } else {
            CardDefaults.cardColors()
        }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), colors = colors) {
        Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
