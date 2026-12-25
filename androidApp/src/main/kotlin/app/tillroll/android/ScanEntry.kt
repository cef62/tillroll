package app.tillroll.android

import androidx.compose.runtime.Composable
import app.tillroll.scan.rememberMlKitScanner
import app.tillroll.scan.ui.ScanFlow

/**
 * The scan flow (step 2B) on the real store and the ML Kit scanner. Saves go through [Store.expenses], so they raise
 * budget alerts (ADR 0150).
 */
@Composable
fun ScanEntry(onClose: () -> Unit) {
    val scanner = rememberMlKitScanner()
    WithStore("Scan receipt", onClose) { store -> ScanFlow(scanner, store.expenses, store.attachments, onClose) }
}
