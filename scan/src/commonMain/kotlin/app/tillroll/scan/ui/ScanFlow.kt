package app.tillroll.scan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tillroll.scan.ReceiptScanner
import app.tillroll.scan.ScanSaver
import app.tillroll.scan.ScannedReceipt
import app.tillroll.scan.findPaymentFor
import app.tillroll.scan.receipt.ReceiptParser
import app.tillroll.scan.scanForm
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.CategoryRepository
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.expense.ExpenseForm
import app.tillroll.shared.ui.components.EmptyState
import app.tillroll.shared.ui.components.ScreenScaffold
import app.tillroll.shared.ui.components.TillrollIcons
import app.tillroll.shared.ui.expense.SuggestCategory
import app.tillroll.shared.ui.expense.findOrAddCategory
import app.tillroll.shared.ui.expense.shownCategories
import app.tillroll.shared.ui.rememberClosing
import app.tillroll.shared.ui.rememberRetained
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Scan and confirm (step 2B): opens the scanner, pre-fills the shared expense form from the parser, suggests a
 * category from [suggest] (the 2C learner) until the user picks one, looks for the Google Pay draft this receipt
 * pays for while the user edits, and saves. [onClose] leaves the flow (saved, cancelled or Back).
 *
 * The state survives the app lock (ADR 0161): unlocking returns to the same form without a new scan.
 * ponytail: process death still starts the scan over; a ViewModel scoped to the navigation entry
 * (lifecycle-viewmodel-navigation3) is the upgrade if that matters.
 */
@Composable
fun ScanFlow(
    scanner: ReceiptScanner,
    expenses: ExpenseRepository,
    attachments: AttachmentRepository,
    categories: CategoryRepository,
    accounts: AccountRepository,
    suggest: suspend (merchant: String) -> CategoryId?,
    onClose: () -> Unit,
    now: () -> Instant = { Clock.System.now() },
    zone: TimeZone = TimeZone.currentSystemDefault(),
) {
    val s = rememberRetained(KEY) { ScanSession() }
    val close = rememberClosing(KEY, onClose)
    val scope = rememberCoroutineScope()
    val allCategories by categories.observeAll().collectAsState(emptyList())

    LaunchedEffect(s.attempt) {
        // Back from the lock with this attempt's scan done: show it, do not open the scanner again.
        if (s.handled == s.attempt) return@LaunchedEffect
        s.scanning = true
        s.failed = false
        val result =
            try {
                scanner.scan()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                s.handled = s.attempt
                s.failed = true
                s.scanning = false
                return@LaunchedEffect
            }
        s.handled = s.attempt
        s.scanning = false
        when {
            result != null -> {
                s.scan = result
                s.form = scanForm(ReceiptParser.parse(result.ocr), now().toLocalDateTime(zone).date)
                s.unlinked = emptySet()
                s.saveFailed = false
            }

            // Closed the scanner on "Scan again": keep the receipt already on screen.
            s.scan == null -> {
                close()
            }
        }
    }
    LaunchedEffect(s.done) { if (s.done) close() }
    SuggestCategory(s.form, suggest) { s.form = it(s.form) }

    val current = s.form
    val money = current?.money()
    val at = current?.occurrence(zone)?.at
    // Follows the form: editing the amount or time looks again, so the card always matches what will be saved.
    val payment by produceState<Expense?>(null, money, at) {
        value = if (money != null && at != null) expenses.findPaymentFor(money, at) else null
    }

    when {
        s.scanning || (current == null && !s.failed) -> {
            Reading(close)
        }

        s.failed && current == null -> {
            Failed(onRetry = { s.attempt++ }, onBack = close)
        }

        else -> {
            ConfirmScanScreen(
                form = checkNotNull(current),
                onFormChange = {
                    s.form = it
                    s.saveFailed = false
                    s.failed = false
                },
                categories = shownCategories(allCategories, current.categoryId),
                onAddCategory = add@{ name ->
                    // One at a time: a second add's end must not clear the first one's flag.
                    if (s.addingCategory || s.saving) return@add
                    s.addingCategory = true
                    scope.launch {
                        try {
                            val id = findOrAddCategory(categories, allCategories, name)
                            if (id == null) s.saveFailed = true
                            s.form = s.form?.copy(categoryId = id ?: return@launch, categoryChosen = true)
                        } finally {
                            s.addingCategory = false
                        }
                    }
                },
                payment = payment,
                linked = payment != null && payment?.id !in s.unlinked,
                onLinkedChange = { on ->
                    payment?.id?.let { s.unlinked = if (on) s.unlinked - it else s.unlinked + it }
                },
                saving = s.saving,
                saveFailed = s.saveFailed,
                scanFailed = s.failed,
                onSave = {
                    val receipt = s.scan ?: return@ConfirmScanScreen
                    if (s.saving || s.done || s.addingCategory) return@ConfirmScanScreen
                    // A date and time valid as text can still fall outside the domain's years in this zone.
                    if (current.occurrence(zone) == null) {
                        s.saveFailed = true
                        return@ConfirmScanScreen
                    }
                    val link = payment?.takeIf { it.id !in s.unlinked }
                    s.saving = true
                    scope.launch {
                        try {
                            // Marking it done is part of the save: if the lock cancels this coroutine, unlocking
                            // closes the flow instead of offering to save the receipt twice.
                            withContext(NonCancellable) {
                                ScanSaver(expenses, attachments, accounts, now).save(current, zone, receipt, link)
                                s.done = true
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            s.saveFailed = true
                        } finally {
                            s.saving = false
                        }
                    }
                },
                onScanAgain = { s.attempt++ },
                onBack = close,
            )
        }
    }
}

private const val KEY = "scan-flow"

/** The flow's state, kept across the app lock. [handled] is the last attempt whose scanner returned. */
private class ScanSession {
    var attempt by mutableIntStateOf(0)
    var handled = -1
    var scanning by mutableStateOf(true)
    var failed by mutableStateOf(false)
    var scan by mutableStateOf<ScannedReceipt?>(null)
    var form by mutableStateOf<ExpenseForm?>(null)
    var unlinked by mutableStateOf(emptySet<ExpenseId>())
    var saving by mutableStateOf(false)
    var saveFailed by mutableStateOf(false)
    var done by mutableStateOf(false)
    var addingCategory by mutableStateOf(false)
}

@Composable
private fun Reading(onBack: () -> Unit) {
    ScreenScaffold(ScanStrings.TITLE, onBack = onBack) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator()
            Text(ScanStrings.READING)
        }
    }
}

@Composable
private fun Failed(
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    ScreenScaffold(ScanStrings.TITLE, onBack = onBack) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EmptyState(TillrollIcons.Scan, ScanStrings.FAILED_TITLE, ScanStrings.FAILED_BODY, Modifier.weight(1f))
            Button(onClick = onRetry, modifier = Modifier.padding(bottom = 32.dp)) { Text(ScanStrings.TRY_AGAIN) }
        }
    }
}
