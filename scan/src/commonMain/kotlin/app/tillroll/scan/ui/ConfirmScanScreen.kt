package app.tillroll.scan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.tillroll.scan.ScanForm
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.ui.components.AmountText
import app.tillroll.shared.ui.components.ScreenScaffold
import kotlinx.datetime.toLocalDateTime

/**
 * The pre-filled expense form after a scan (step 2B). Stateless: [ScanFlow] owns the state, so each state can be
 * shown and screenshot-tested alone. Errors show under each invalid field. Save stays enabled (a disabled button's
 * text fails the contrast check and tells nothing); [onSave] is called only for a valid form.
 */
@Composable
fun ConfirmScanScreen(
    form: ScanForm,
    onFormChange: (ScanForm) -> Unit,
    payment: Expense?,
    linked: Boolean,
    onLinkedChange: (Boolean) -> Unit,
    saving: Boolean,
    saveFailed: Boolean,
    scanFailed: Boolean,
    onSave: () -> Unit,
    onScanAgain: () -> Unit,
    onBack: () -> Unit,
) {
    ScreenScaffold(ScanStrings.CONFIRM_TITLE, onBack = onBack) { padding ->
        Column(
            Modifier
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Field(
                ScanStrings.AMOUNT,
                form.amount,
                { onFormChange(form.copy(amount = it)) },
                error = ScanStrings.AMOUNT_ERROR.takeIf { form.money() == null },
                keyboard = KeyboardType.Decimal,
            )
            SingleChoiceSegmentedButtonRow(
                Modifier.fillMaxWidth().semantics { contentDescription = ScanStrings.CURRENCY },
            ) {
                Currency.entries.forEachIndexed { i, currency ->
                    SegmentedButton(
                        selected = form.currency == currency,
                        onClick = { onFormChange(form.copy(currency = currency)) },
                        shape = SegmentedButtonDefaults.itemShape(i, Currency.entries.size),
                    ) { Text(currency.name) }
                }
            }
            Field(
                ScanStrings.DATE,
                form.date,
                { onFormChange(form.copy(date = it)) },
                hint = ScanStrings.DATE_HINT,
                error = ScanStrings.DATE_ERROR.takeIf { form.localDate() == null },
            )
            Field(
                ScanStrings.TIME,
                form.time,
                { onFormChange(form.copy(time = it)) },
                hint = ScanStrings.TIME_HINT,
                error = ScanStrings.TIME_ERROR.takeIf { !form.timeValid },
            )
            Field(
                ScanStrings.SHOP,
                form.shop,
                { onFormChange(form.copy(shop = it)) },
                error = ScanStrings.SHOP_ERROR.takeIf { !form.shopValid },
                keyboard = KeyboardType.Text,
            )
            Field(
                ScanStrings.RETURN_BY,
                form.returnBy,
                { onFormChange(form.copy(returnBy = it)) },
                hint = ScanStrings.DATE_HINT,
                error = ScanStrings.OPTIONAL_DATE_ERROR.takeIf { !form.returnByValid },
            )
            Field(
                ScanStrings.WARRANTY,
                form.warrantyUntil,
                { onFormChange(form.copy(warrantyUntil = it)) },
                hint = ScanStrings.DATE_HINT,
                error = ScanStrings.OPTIONAL_DATE_ERROR.takeIf { !form.warrantyValid },
            )
            PaymentCard(payment, linked, onLinkedChange, hasTime = form.localTime() != null)
            if (saveFailed) {
                Text(ScanStrings.SAVE_FAILED, color = MaterialTheme.colorScheme.error)
            }
            if (scanFailed) {
                Text(ScanStrings.RESCAN_FAILED, color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = { if (form.isValid) onSave() },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(ScanStrings.SAVE) }
            OutlinedButton(
                onClick = onScanAgain,
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(ScanStrings.SCAN_AGAIN) }
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    error: String?,
    hint: String? = null,
    keyboard: KeyboardType = KeyboardType.Number,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = hint?.let { { Text(it) } },
        isError = error != null,
        // ATF reads the default outline colour around a filled field's label as text: 4.29:1 on the light surface,
        // under the 4.5:1 minimum. A darker border and label pass in both themes.
        colors =
            OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedLabelColor = MaterialTheme.colorScheme.onSurface,
                focusedPlaceholderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurface,
            ),
        supportingText = error?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}

@Composable
private fun PaymentCard(
    payment: Expense?,
    linked: Boolean,
    onLinkedChange: (Boolean) -> Unit,
    hasTime: Boolean,
) {
    if (payment == null) {
        Text(
            if (hasTime) ScanStrings.NO_PAYMENT else ScanStrings.NO_TIME,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(ScanStrings.PAYMENT_FOUND, style = MaterialTheme.typography.titleSmall)
            Text(payment.merchant, style = MaterialTheme.typography.bodyMedium)
            val at = payment.occurrence.at?.toLocalDateTime(payment.occurrence.zone)
            Row {
                AmountText(payment.amount.toString(), Modifier.weight(1f))
                if (at != null) Text("${at.date} ${at.time.toString().take(5)}")
            }
            // The whole row toggles, so the target is the row's 48 dp, not the switch alone.
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(value = linked, role = Role.Switch, onValueChange = onLinkedChange),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(ScanStrings.LINK, Modifier.weight(1f))
                Switch(checked = linked, onCheckedChange = null)
            }
        }
    }
}
