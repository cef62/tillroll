package app.tillroll.android

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.tillroll.data.TillrollData
import app.tillroll.scan.rememberMlKitScanner
import app.tillroll.scan.ui.ScanFlow
import app.tillroll.shared.ui.components.EmptyState
import app.tillroll.shared.ui.components.ScreenScaffold
import app.tillroll.shared.ui.components.TillrollIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The scan flow (step 2B) on the real store and the ML Kit scanner. Category and budget alerts after a save: 2Z. */
@Composable
fun ScanEntry(onClose: () -> Unit) {
    val context = LocalContext.current
    val scanner = rememberMlKitScanner()
    // Keystore unwrap, file reads and loading SQLCipher's native library: never on the main thread.
    val opened by produceState<TillrollData.Opened?>(null) {
        value = withContext(Dispatchers.IO) { AppData.open(context) }
    }
    when (val o = opened) {
        null -> Unit
        is TillrollData.Opened.Ready -> ScanFlow(scanner, o.data.expenses, o.data.attachments, onClose)
        // KeyLost changed nothing (ADR 0040); saying so is all this screen can do until restore (2E) exists.
        else ->
            ScreenScaffold("Scan receipt", onBack = onClose) { padding ->
                EmptyState(
                    TillrollIcons.Scan,
                    "Your data could not be opened",
                    "Nothing was changed or deleted. Close Tillroll and open it again.",
                    Modifier.padding(padding),
                )
            }
    }
}
