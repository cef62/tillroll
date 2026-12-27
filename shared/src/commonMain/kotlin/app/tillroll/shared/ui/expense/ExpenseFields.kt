package app.tillroll.shared.ui.expense

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.ReimbursementStatus
import app.tillroll.shared.expense.ExpenseForm
import app.tillroll.shared.ui.components.DatePickerButton

/**
 * The expense fields, shared by the add/edit form and the scan confirm screen (ADR 0160). Stateless; errors show
 * under each invalid field. The caller puts them in a scrolling column. [categories] are the active ones (the
 * form's own category is shown even when archived); [onAddCategory] creates one by name and selects it.
 */
@Composable
fun ExpenseFields(
    form: ExpenseForm,
    onFormChange: (ExpenseForm) -> Unit,
    categories: List<Category>,
    onAddCategory: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FormField(
            ExpenseStrings.AMOUNT,
            form.amount,
            { onFormChange(form.copy(amount = it)) },
            error = ExpenseStrings.AMOUNT_ERROR.takeIf { form.money() == null },
            keyboard = KeyboardType.Decimal,
        )
        Choice(
            ExpenseStrings.CURRENCY,
            Currency.entries,
            form.currency,
            { it.name },
        ) { onFormChange(form.withCurrency(it)) }
        FormField(
            ExpenseStrings.CONVERTED,
            form.converted,
            { onFormChange(form.copy(converted = it)) },
            error = ExpenseStrings.CONVERTED_ERROR.takeIf { !form.convertedValid },
            keyboard = KeyboardType.Decimal,
            suffix = form.convertedCurrency.name,
        )
        FormField(
            ExpenseStrings.DATE,
            form.date,
            { onFormChange(form.copy(date = it)) },
            hint = ExpenseStrings.DATE_HINT,
            error = ExpenseStrings.DATE_ERROR.takeIf { form.localDate() == null },
            trailing = {
                DatePickerButton(ExpenseStrings.DATE, form.localDate()) { onFormChange(form.copy(date = it)) }
            },
        )
        FormField(
            ExpenseStrings.TIME,
            form.time,
            { onFormChange(form.copy(time = it)) },
            hint = ExpenseStrings.TIME_HINT,
            error = ExpenseStrings.TIME_ERROR.takeIf { !form.timeValid },
        )
        FormField(
            ExpenseStrings.SHOP,
            form.merchant,
            { onFormChange(form.copy(merchant = it)) },
            error = ExpenseStrings.SHOP_ERROR.takeIf { !form.merchantValid },
            keyboard = KeyboardType.Text,
        )
        CategoryPicker(form, onFormChange, categories, onAddCategory)
        Choice(ExpenseStrings.PAID_WITH, listOf(false, true), form.cash, {
            if (it) ExpenseStrings.CASH else ExpenseStrings.CARD
        }) { onFormChange(form.copy(cash = it)) }
        // The whole row toggles, so the target is the row's 48 dp, not the switch alone.
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = form.work, role = Role.Switch) { onFormChange(form.copy(work = it)) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(ExpenseStrings.WORK, Modifier.weight(1f))
            Switch(checked = form.work, onCheckedChange = null)
        }
        if (form.work) {
            Choice(
                ExpenseStrings.REIMBURSEMENT,
                ReimbursementStatus.entries,
                form.reimbursementStatus,
                ExpenseStrings::status,
            ) { onFormChange(form.copy(reimbursementStatus = it)) }
        }
        FormField(
            ExpenseStrings.NOTE,
            form.note,
            { onFormChange(form.copy(note = it)) },
            error = null,
            keyboard = KeyboardType.Text,
            singleLine = false,
        )
        FormField(
            ExpenseStrings.RETURN_BY,
            form.returnBy,
            { onFormChange(form.copy(returnBy = it)) },
            hint = ExpenseStrings.DATE_HINT,
            error = ExpenseStrings.OPTIONAL_DATE_ERROR.takeIf { !form.returnByValid },
            trailing = {
                DatePickerButton(ExpenseStrings.RETURN_BY, form.returnByDate()) {
                    onFormChange(form.copy(returnBy = it))
                }
            },
        )
        FormField(
            ExpenseStrings.WARRANTY,
            form.warrantyUntil,
            { onFormChange(form.copy(warrantyUntil = it)) },
            hint = ExpenseStrings.DATE_HINT,
            error = ExpenseStrings.OPTIONAL_DATE_ERROR.takeIf { !form.warrantyValid },
            trailing = {
                DatePickerButton(ExpenseStrings.WARRANTY, form.warrantyDate()) {
                    onFormChange(form.copy(warrantyUntil = it))
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryPicker(
    form: ExpenseForm,
    onFormChange: (ExpenseForm) -> Unit,
    categories: List<Category>,
    onAddCategory: (String) -> Unit,
) {
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(ExpenseStrings.CATEGORY, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Picking a chip, None included, is the user's choice: no later suggestion replaces it.
            FilterChip(
                selected = form.categoryId == null,
                onClick = { onFormChange(form.copy(categoryId = null, categoryChosen = true)) },
                label = { Text(ExpenseStrings.NO_CATEGORY) },
            )
            categories.forEach { category ->
                FilterChip(
                    selected = form.categoryId == category.id,
                    onClick = { onFormChange(form.copy(categoryId = category.id, categoryChosen = true)) },
                    label = { Text(category.name) },
                )
            }
            FilterChip(
                selected = adding,
                onClick = { adding = !adding },
                label = { Text(ExpenseStrings.NEW_CATEGORY) },
            )
        }
        if (form.categoryId != null && !form.categoryChosen) {
            Text(
                ExpenseStrings.SUGGESTED,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (adding) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    FormField(
                        ExpenseStrings.NEW_CATEGORY_NAME,
                        name,
                        { name = it },
                        error = null,
                        keyboard = KeyboardType.Text,
                    )
                }
                OutlinedButton(onClick = {
                    if (name.isNotBlank()) {
                        onAddCategory(name.trim())
                        name = ""
                        adding = false
                    }
                }) { Text(ExpenseStrings.ADD_CATEGORY) }
            }
        }
    }
}

@Composable
private fun <T> Choice(
    label: String,
    options: List<T>,
    selected: T,
    text: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().semantics { contentDescription = label }) {
            options.forEachIndexed { i, option ->
                SegmentedButton(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text(text(option)) }
            }
        }
    }
}

/** A labelled text field with its error below; shared by every form so they look and read the same. */
@Composable
fun FormField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    error: String?,
    hint: String? = null,
    keyboard: KeyboardType = KeyboardType.Number,
    suffix: String? = null,
    singleLine: Boolean = true,
    trailing: @Composable (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = hint?.let { { Text(it) } },
        suffix = suffix?.let { { Text(it) } },
        trailingIcon = trailing,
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
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}
