package app.tillroll.android

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.tillroll.scan.rememberMlKitScanner
import app.tillroll.scan.ui.ScanFlow
import app.tillroll.security.AndroidAppLock
import app.tillroll.shared.domain.CategoryId
import app.tillroll.spending.CategoryLearner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * The scan flow (step 2B) on the real store and the ML Kit scanner, with the category learner (2C) and the app
 * lock's allowance for the scanner (ADR 0111). Saves go through [Store.expenses], so they raise budget alerts
 * (ADR 0150).
 */
@Composable
fun ScanEntry(onClose: () -> Unit) {
    val context = LocalContext.current
    val scanner = rememberMlKitScanner { AndroidAppLock.get(context).allowExternalActivity() }
    WithStore("Scan receipt", onClose) { store ->
        ScanFlow(
            scanner,
            store.expenses,
            store.attachments,
            store.categories,
            store.accounts,
            suggest = store::suggestCategory,
            onClose = onClose,
        )
    }
}

/** The category the user last chose for this shop (ADR 0100), learned from the stored expenses. */
suspend fun Store.suggestCategory(merchant: String): CategoryId? =
    withContext(Dispatchers.IO) {
        CategoryLearner.learn(data.expenses.all(), categories.observeAll().first()).suggest(merchant)
    }
