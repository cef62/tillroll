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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tillroll.scan.ReceiptScanner
import app.tillroll.scan.ScanForm
import app.tillroll.scan.ScanSaver
import app.tillroll.scan.ScannedReceipt
import app.tillroll.scan.findPaymentFor
import app.tillroll.scan.receipt.ReceiptParser
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.ui.components.EmptyState
import app.tillroll.shared.ui.components.ScreenScaffold
import app.tillroll.shared.ui.components.TillrollIcons
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Scan and confirm (step 2B): opens the scanner, pre-fills the form from the parser, looks for the Google Pay draft
 * this receipt pays for while the user edits, and saves. [onClose] leaves the flow (saved, cancelled or Back).
 *
 * ponytail: the state lives in the composition, so a recreated activity starts the scan over. MainActivity handles
 * rotation and other configuration changes itself, so only process death loses it; a ViewModel scoped to the
 * navigation entry (lifecycle-viewmodel-navigation3) is the upgrade if that matters.
 */
@Composable
fun ScanFlow(
    scanner: ReceiptScanner,
    expenses: ExpenseRepository,
    attachments: AttachmentRepository,
    onClose: () -> Unit,
    now: () -> Instant = { Clock.System.now() },
    zone: TimeZone = TimeZone.currentSystemDefault(),
    suggestCategory: suspend (merchant: String) -> CategoryId? = { null },
) {
    var attempt by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var scan by remember { mutableStateOf<ScannedReceipt?>(null) }
    var form by remember { mutableStateOf<ScanForm?>(null) }
    var unlinked by remember { mutableStateOf(emptySet<ExpenseId>()) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(attempt) {
        scanning = true
        failed = false
        val result =
            try {
                scanner.scan()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
                scanning = false
                return@LaunchedEffect
            }
        scanning = false
        when {
            result != null -> {
                scan = result
                form = ScanForm.from(ReceiptParser.parse(result.ocr), now().toLocalDateTime(zone).date)
                unlinked = emptySet()
                saveFailed = false
            }
            // Closed the scanner on "Scan again": keep the receipt already on screen.
            scan == null -> onClose()
        }
    }

    val current = form
    val money = current?.money()
    val at = current?.occurrence(zone)?.at
    // Follows the form: editing the amount or time looks again, so the card always matches what will be saved.
    val payment by produceState<Expense?>(null, money, at) {
        value = if (money != null && at != null) expenses.findPaymentFor(money, at) else null
    }

    when {
        scanning || (current == null && !failed) -> Reading(onClose)
        failed && current == null -> Failed(onRetry = { attempt++ }, onBack = onClose)
        else ->
            ConfirmScanScreen(
                form = checkNotNull(current),
                onFormChange = {
                    form = it
                    saveFailed = false
                    failed = false
                },
                payment = payment,
                linked = payment != null && payment?.id !in unlinked,
                onLinkedChange = { on ->
                    payment?.id?.let { unlinked = if (on) unlinked - it else unlinked + it }
                },
                saving = saving,
                saveFailed = saveFailed,
                scanFailed = failed,
                onSave = {
                    val receipt = scan ?: return@ConfirmScanScreen
                    if (saving) return@ConfirmScanScreen
                    // A date and time valid as text can still fall outside the domain's years in this zone.
                    if (current.occurrence(zone) == null) {
                        saveFailed = true
                        return@ConfirmScanScreen
                    }
                    val link = payment?.takeIf { it.id !in unlinked }
                    saving = true
                    scope.launch {
                        try {
                            ScanSaver(expenses, attachments, suggestCategory, now).save(current, zone, receipt, link)
                            onClose()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            saveFailed = true
                        } finally {
                            saving = false
                        }
                    }
                },
                onScanAgain = { attempt++ },
                onBack = onClose,
            )
    }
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
