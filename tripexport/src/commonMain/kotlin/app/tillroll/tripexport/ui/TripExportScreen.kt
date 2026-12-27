package app.tillroll.tripexport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.tillroll.shared.ui.components.DatePickerButton
import app.tillroll.shared.ui.components.ScreenScaffold
import app.tillroll.shared.ui.components.SectionHeader
import app.tillroll.tripexport.parseDate

/** One exchange-rate field: e.g. "1 EUR in USD", the typed text, where the value came from, and an error. */
data class RateField(
    val label: String,
    val text: String,
    val source: String,
    val error: String? = null,
)

/** The outcome of an export, shown before sharing so the user sees the zip's size (plan: zip too heavy to email). */
data class ExportDone(
    val csvName: String,
    val rows: Int,
    val zipName: String?,
    val receipts: Int,
    val zipBytes: Long,
    val unreadable: Int,
)

data class TripExportUi(
    val from: String,
    val to: String,
    val fromError: String? = null,
    val toError: String? = null,
    val templates: List<String>,
    val selected: Int,
    val templateMessage: String? = null,
    val rates: List<RateField>,
    /** e.g. "12 work expenses, 9 receipts. 2 drafts not included: confirm them first." */
    val summary: String,
    val busy: Boolean = false,
    val error: String? = null,
    val done: ExportDone? = null,
)

/**
 * Trip export (ADR 0170): date range, template, exchange rates, then Export and Share. Stateless; the Android route
 * owns the state, the store and the files. Export stays enabled while idle and the route ignores a tap on an invalid
 * form, as the scan form does (ADR 0090).
 */
@Composable
fun TripExportScreen(
    state: TripExportUi,
    onFrom: (String) -> Unit,
    onTo: (String) -> Unit,
    onTemplate: (Int) -> Unit,
    onAddTemplate: () -> Unit,
    onRate: (Int, String) -> Unit,
    onRefreshRate: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    onBack: () -> Unit,
) {
    ScreenScaffold(TripStrings.TITLE, onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SectionHeader(TripStrings.DATES)
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField(TripStrings.FROM, state.from, onFrom, state.fromError)
                DateField(TripStrings.TO, state.to, onTo, state.toError)
                Text(state.summary, style = MaterialTheme.typography.bodyMedium)
            }

            SectionHeader(TripStrings.TEMPLATE)
            Column(Modifier.selectableGroup()) {
                state.templates.forEachIndexed { i, name ->
                    ListItem(
                        headlineContent = { Text(name) },
                        leadingContent = { RadioButton(selected = i == state.selected, onClick = null) },
                        modifier =
                            Modifier.selectable(
                                selected = i == state.selected,
                                role = Role.RadioButton,
                                onClick = { onTemplate(i) },
                            ),
                    )
                }
            }
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onAddTemplate) { Text(TripStrings.ADD_TEMPLATE) }
                state.templateMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }

            SectionHeader(TripStrings.RATES)
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.rates.forEachIndexed { i, rate ->
                    Field(rate.label, rate.text, { onRate(i, it) }, rate.error, rate.source, KeyboardType.Decimal)
                }
                OutlinedButton(onClick = onRefreshRate, enabled = !state.busy) { Text(TripStrings.REFRESH_RATE) }
            }

            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onExport, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.busy) TripStrings.EXPORTING else TripStrings.EXPORT)
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                state.done?.let { DoneCard(it, onShare) }
            }
        }
    }
}

@Composable
private fun DoneCard(
    done: ExportDone,
    onShare: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(TripStrings.READY, style = MaterialTheme.typography.titleMedium)
            Text(TripStrings.csvLine(done.csvName, done.rows))
            done.zipName?.let { Text(TripStrings.zipLine(it, done.receipts, done.zipBytes)) }
            if (done.unreadable >
                0
            ) {
                Text(TripStrings.unreadable(done.unreadable), color = MaterialTheme.colorScheme.error)
            }
            Row { Button(onClick = onShare) { Text(TripStrings.SHARE) } }
        }
    }
}

@Composable
private fun DateField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    error: String?,
) = Field(label, value, onChange, error, TripStrings.DATE_HINT, KeyboardType.Number) {
    DatePickerButton(label, parseDate(value), onChange)
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    error: String?,
    hint: String,
    keyboard: KeyboardType,
    trailing: @Composable (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        trailingIcon = trailing,
        isError = error != null,
        // Same contrast fix as the scan form (learning 2026-12-16-2B): the default outline and label fail ATF.
        colors =
            OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedLabelColor = MaterialTheme.colorScheme.onSurface,
            ),
        supportingText = { Text(error ?: hint) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}

object TripStrings {
    const val TITLE = "Trip export"
    const val DATES = "Dates"
    const val FROM = "From"
    const val TO = "To"
    const val DATE_HINT = "yyyy-mm-dd, e.g. 2026-03-02"
    const val TEMPLATE = "Template"
    const val ADD_TEMPLATE = "Add template from file"
    const val RATES = "Exchange rates"
    const val REFRESH_RATE = "Get today's ECB rate"
    const val EXPORT = "Export"
    const val EXPORTING = "Exporting…"
    const val READY = "Export ready"
    const val SHARE = "Share"
    const val BAD_DATE = "Use yyyy-mm-dd"
    const val TO_BEFORE_FROM = "Must be on or after From"
    const val BAD_RATE = "Enter a rate above 0, e.g. 1.09"

    fun rateLabel(
        from: String,
        to: String,
    ) = "1 $from in $to"

    fun summary(
        expenses: Int,
        receipts: Int,
        drafts: Int,
    ): String {
        val main = "${plural(expenses, "work expense")}, ${plural(receipts, "receipt")}."
        return if (drafts == 0) main else "$main ${plural(drafts, "draft")} not included: confirm them first."
    }

    fun csvLine(
        name: String,
        rows: Int,
    ) = "$name: ${plural(rows, "row")}"

    fun zipLine(
        name: String,
        files: Int,
        bytes: Long,
    ) = "$name: ${plural(files, "file")}, ${size(bytes)}"

    fun unreadable(count: Int) =
        "${plural(count, "receipt")} could not be read and ${if (count == 1) "is" else "are"} not in the zip"

    fun size(bytes: Long): String =
        if (bytes <
            1_000_000
        ) {
            "${(bytes + 999) / 1000} KB"
        } else {
            "${bytes / 1_000_000}.${bytes % 1_000_000 / 100_000} MB"
        }

    private fun plural(
        n: Int,
        word: String,
    ) = "$n $word${if (n == 1) "" else "s"}"
}
