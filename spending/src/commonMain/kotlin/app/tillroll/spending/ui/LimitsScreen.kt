package app.tillroll.spending.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetId
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Money
import app.tillroll.shared.ui.components.AmountText
import app.tillroll.shared.ui.components.ScreenScaffold
import app.tillroll.shared.ui.components.SectionHeader
import app.tillroll.shared.ui.components.TillrollIcons
import app.tillroll.spending.BudgetStatus
import app.tillroll.spending.display
import app.tillroll.spending.parseLimit
import kotlinx.datetime.YearMonth

/**
 * The Budgets tab: this month's limits with how much of each is used, and the categories. Tapping a limit or a
 * category edits it in a dialog. Categories are archived, never deleted, so old expenses keep their category.
 */
@Composable
fun LimitsScreen(
    month: YearMonth,
    statuses: List<BudgetStatus>,
    categories: List<Category>,
    onSaveLimit: (editing: BudgetId?, categoryId: CategoryId?, limit: Money) -> Unit,
    onDeleteLimit: (BudgetId) -> Unit,
    onSaveCategory: (editing: Category?, name: String) -> Unit,
    onArchiveCategory: (Category) -> Unit,
    modifier: Modifier = Modifier,
) {
    // null: no dialog; a LimitEdit with budget null: a new limit.
    var limitDialog by remember { mutableStateOf<LimitEdit?>(null) }
    var categoryDialog by remember { mutableStateOf<CategoryEdit?>(null) }
    val active = categories.filterNot { it.archived }

    ScreenScaffold(
        SpendingStrings.BUDGETS,
        modifier,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { limitDialog = LimitEdit(null) },
                // Material clears the text's semantics, so the icon carries the label (learning 2026-12-16-2.0b).
                icon = { Icon(TillrollIcons.Add, contentDescription = SpendingStrings.SET_LIMIT) },
                text = { Text(SpendingStrings.SET_LIMIT) },
            )
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item { SectionHeader(SpendingStrings.limitsIn(month.display())) }
            if (statuses.isEmpty()) {
                item {
                    Text(
                        SpendingStrings.NO_LIMITS,
                        Modifier.padding(horizontal = 16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(statuses.sortedWith(compareBy({ it.limit.currency }, { it.budget.categoryId != null }))) { status ->
                LimitRow(status, categoryName(status, categories)) { limitDialog = LimitEdit(status.budget) }
            }
            item { SectionHeader(SpendingStrings.CATEGORIES) }
            items(active) { category ->
                ListItem(
                    headlineContent = { Text(category.name) },
                    modifier = Modifier.clickable { categoryDialog = CategoryEdit(category) },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(SpendingStrings.ADD_CATEGORY) },
                    modifier = Modifier.clickable { categoryDialog = CategoryEdit(null) },
                    leadingContent = { Icon(TillrollIcons.Add, contentDescription = null) },
                )
            }
            // Room for the floating button over the last row.
            item { Row(Modifier.heightIn(min = 88.dp)) {} }
        }
    }

    limitDialog?.let { edit ->
        LimitDialog(
            editing = edit.budget,
            categories = categories,
            onSave = { categoryId, limit ->
                onSaveLimit(edit.budget?.id, categoryId, limit)
                limitDialog = null
            },
            onDelete = {
                edit.budget?.let { onDeleteLimit(it.id) }
                limitDialog = null
            },
            onDismiss = { limitDialog = null },
        )
    }
    categoryDialog?.let { edit ->
        CategoryDialog(
            editing = edit.category,
            onSave = { name ->
                onSaveCategory(edit.category, name)
                categoryDialog = null
            },
            onArchive = {
                edit.category?.let(onArchiveCategory)
                categoryDialog = null
            },
            onDismiss = { categoryDialog = null },
        )
    }
}

private data class LimitEdit(
    val budget: Budget?,
)

private data class CategoryEdit(
    val category: Category?,
)

@Composable
private fun LimitRow(
    status: BudgetStatus,
    name: String,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(name) },
        modifier = Modifier.clickable(onClick = onClick),
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Bar(status.percent / 100f, levelColor(status.level, MaterialTheme.colorScheme.primary))
                Text(SpendingStrings.used(status.percent, status.limit.display()))
            }
        },
        trailingContent = { AmountText(status.spent.display(), style = MaterialTheme.typography.titleMedium) },
    )
}

/** A dialog window around [form]. The forms are separate so tests can drive them without a dialog window. */
@Composable
private fun FormDialog(
    onDismiss: () -> Unit,
    form: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            form()
        }
    }
}

@Composable
private fun LimitDialog(
    editing: Budget?,
    categories: List<Category>,
    onSave: (CategoryId?, Money) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) = FormDialog(onDismiss) { LimitForm(editing, categories, onSave, onDelete, onDismiss) }

@Composable
private fun CategoryDialog(
    editing: Category?,
    onSave: (String) -> Unit,
    onArchive: () -> Unit,
    onDismiss: () -> Unit,
) = FormDialog(onDismiss) { CategoryForm(editing, onSave, onArchive, onDismiss) }

/** Title, scrolling fields and the button row of a dialog, laid out like Material's alert dialog. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormLayout(
    title: String,
    buttons: @Composable () -> Unit,
    fields: @Composable () -> Unit,
) {
    Column(Modifier.padding(24.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Column(Modifier.weight(1f, fill = false).padding(top = 16.dp).verticalScroll(rememberScrollState())) {
            fields()
        }
        // Wraps like Material's alert dialog when large text does not fit three buttons on one line.
        FlowRow(
            Modifier.align(Alignment.End).padding(top = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) { buttons() }
    }
}

/**
 * Edits a limit: category (or all spending), currency and amount. The amount takes a point or a comma as the
 * decimal mark and must be positive with at most two decimals.
 */
@Composable
fun LimitForm(
    editing: Budget?,
    categories: List<Category>,
    onSave: (CategoryId?, Money) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var categoryId by remember { mutableStateOf(editing?.categoryId) }
    var currency by remember { mutableStateOf(editing?.monthlyLimit?.currency ?: Currency.EUR) }
    var amount by remember { mutableStateOf(editing?.monthlyLimit?.toDecimal().orEmpty()) }
    val limit = parseLimit(amount, currency)
    // A limit on a category archived since keeps it in the list, so saving does not move the limit.
    val choices = listOf<Category?>(null) + categories.filter { !it.archived || it.id == editing?.categoryId }

    FormLayout(
        title = if (editing == null) SpendingStrings.SET_LIMIT else SpendingStrings.EDIT_LIMIT,
        buttons = {
            if (editing != null) TextButton(onClick = onDelete) { Text(SpendingStrings.DELETE) }
            TextButton(onClick = onDismiss) { Text(SpendingStrings.CANCEL) }
            TextButton(onClick = { limit?.let { onSave(categoryId, it) } }, enabled = limit != null) {
                Text(SpendingStrings.SAVE)
            }
        },
    ) {
        Text(SpendingStrings.CATEGORY, style = MaterialTheme.typography.labelLarge)
        choices.forEach { category ->
            val selected = categoryId == category?.id
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected, role = Role.RadioButton) { categoryId = category?.id },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected, onClick = null)
                Text(category?.name ?: SpendingStrings.ALL_SPENDING, Modifier.padding(start = 16.dp))
            }
        }
        Text(SpendingStrings.CURRENCY, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Currency.entries.forEach {
                FilterChip(
                    selected = currency == it,
                    onClick = { currency = it },
                    label = { Text(it.name) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        OutlinedTextField(
            value = amount,
            onValueChange = { amount = it },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            label = { Text(SpendingStrings.MONTHLY_LIMIT) },
            supportingText = { Text(SpendingStrings.LIMIT_HINT) },
            isError = amount.isNotBlank() && limit == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
        )
    }
}

/** Adds or renames a category; an existing one can be archived. */
@Composable
fun CategoryForm(
    editing: Category?,
    onSave: (String) -> Unit,
    onArchive: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(editing?.name.orEmpty()) }
    FormLayout(
        title = if (editing == null) SpendingStrings.ADD_CATEGORY else SpendingStrings.EDIT_CATEGORY,
        buttons = {
            if (editing != null) TextButton(onClick = onArchive) { Text(SpendingStrings.ARCHIVE) }
            TextButton(onClick = onDismiss) { Text(SpendingStrings.CANCEL) }
            TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(SpendingStrings.SAVE) }
        },
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(SpendingStrings.NAME) },
            singleLine = true,
        )
    }
}
