package app.tillroll.android

import android.content.Context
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
import app.tillroll.spending.CategoryLearner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The encrypted store, opened once per process and kept open (step 2B; the first screen that needs it opens it).
 * A failed open is not cached, so the next screen tries again.
 *
 * ponytail: no close and no lock integration; the app lock (2D) leaves the data key alone, so a process-wide
 * handle is enough until a lane needs to reopen the store (restore from export, 2E).
 */
object AppData {
    private val lock = Mutex()
    private var data: TillrollData? = null

    suspend fun open(context: Context): TillrollData.Opened =
        lock.withLock {
            data?.let { return@withLock TillrollData.Opened.Ready(it) }
            // Keystore unwrap, file reads and loading SQLCipher's native library: never on the main thread.
            withContext(Dispatchers.IO) { TillrollData.open(context) }.also {
                if (it is TillrollData.Opened.Ready) data = it.data
            }
        }
}

/** The scan flow on the real store and the ML Kit scanner. Budget alerts after a save are left to step 2Z. */
@Composable
fun ScanEntry(onClose: () -> Unit) {
    val context = LocalContext.current
    val scanner = rememberMlKitScanner()
    val opened by produceState<TillrollData.Opened?>(null) { value = AppData.open(context) }
    when (val o = opened) {
        null -> Unit
        is TillrollData.Opened.Ready ->
            ScanFlow(scanner, o.data.expenses, o.data.attachments, onClose, suggestCategory = { merchant ->
                // Category from the user's past choices for this shop (step 2C, ADR 0100).
                CategoryLearner
                    .learn(
                        o.data.expenses.all(),
                        o.data.categories
                            .observeAll()
                            .first(),
                    ).suggest(merchant)
            })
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
