package app.tillroll.spending.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.ui.components.AmountText
import app.tillroll.shared.ui.components.AttachmentItem
import app.tillroll.shared.ui.components.EmptyState
import app.tillroll.shared.ui.components.ExpenseRow
import app.tillroll.shared.ui.components.PreviewPage
import app.tillroll.shared.ui.components.ScreenScaffold
import app.tillroll.shared.ui.components.SectionHeader
import app.tillroll.shared.ui.components.TillrollIcons
import app.tillroll.shared.ui.expense.ExpenseStrings
import app.tillroll.spending.display
import app.tillroll.spending.displayShort
import kotlinx.datetime.YearMonth

/**
 * The Expenses tab: drafts waiting for confirmation (from any month) first, then the confirmed expenses of [month],
 * newest first. Each row opens the expense.
 */
@Composable
fun ExpensesScreen(
    month: YearMonth,
    drafts: List<Expense>,
    confirmed: List<Expense>,
    categories: List<Category>,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpen: (Expense) -> Unit,
    onAdd: () -> Unit,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val names = categories.associate { it.id to it.name }
    ScreenScaffold(
        SpendingStrings.EXPENSES,
        modifier,
        actions = {
            IconButton(onClick = onScan) {
                Icon(TillrollIcons.Scan, contentDescription = SpendingStrings.SCAN_RECEIPT)
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                // Material clears the text's semantics, so the icon carries the label (learning 2026-12-16-2.0b).
                icon = { Icon(TillrollIcons.Add, contentDescription = SpendingStrings.ADD_EXPENSE) },
                text = { Text(SpendingStrings.ADD_EXPENSE) },
            )
        },
    ) { padding ->
        val label = month.display()
        if (drafts.isEmpty() && confirmed.isEmpty()) {
            Column(Modifier.padding(padding)) {
                MonthSwitcher(label, onPrevious, onNext)
                EmptyState(
                    TillrollIcons.Expenses,
                    SpendingStrings.noExpenses(label),
                    SpendingStrings.NO_EXPENSES_BODY,
                    Modifier.weight(1f),
                )
            }
        } else {
            LazyColumn(contentPadding = padding) {
                if (drafts.isNotEmpty()) {
                    item { SectionHeader(SpendingStrings.TO_CONFIRM) }
                    items(drafts, key = { "d" + it.id.value }) { ExpenseListRow(it, names, onOpen) }
                }
                item { MonthSwitcher(label, onPrevious, onNext) }
                if (confirmed.isEmpty()) {
                    item {
                        Text(
                            SpendingStrings.noExpenses(label),
                            Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(confirmed, key = { "c" + it.id.value }) { ExpenseListRow(it, names, onOpen) }
                // Keeps the last row clear of the floating button.
                item { Column(Modifier.heightIn(min = 88.dp)) {} }
            }
        }
    }
}

@Composable
private fun ExpenseListRow(
    expense: Expense,
    names: Map<CategoryId, String>,
    onOpen: (Expense) -> Unit,
) {
    val supporting =
        listOfNotNull(
            expense.occurrence.date.displayShort(),
            expense.categoryId?.let { names[it] } ?: SpendingStrings.NO_CATEGORY,
            SpendingStrings.WORK.takeIf { expense.reimbursement != null },
        ).joinToString(" · ")
    ExpenseRow(
        title = expense.merchant.ifBlank { SpendingStrings.NO_SHOP },
        supporting = supporting,
        amount = expense.amount.display(),
        onClick = { onOpen(expense) },
    )
}

/**
 * One expense. A draft shows a confirm card with the category choice, preselected with [suggested] when the draft
 * has none, so confirming is one tap and the category is always one the user saw. [suggestionReady] false: the
 * suggestion is still loading, so Confirm waits rather than save "no category" by accident. [expense] null: it was
 * deleted. [preview] draws a page of an attachment.
 */
@Composable
fun ExpenseDetailScreen(
    expense: Expense?,
    categories: List<Category>,
    account: Account?,
    attachments: List<Attachment>,
    suggested: CategoryId?,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onConfirm: (CategoryId?) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    suggestionReady: Boolean = true,
    preview: suspend (Attachment, page: Int, maxPixels: Int) -> PreviewPage? = { _, _, _ -> null },
) {
    var confirmDelete by remember { mutableStateOf(false) }
    ScreenScaffold(
        SpendingStrings.EXPENSE,
        modifier,
        onBack = onBack,
        actions = { if (expense != null) TextButton(onClick = onEdit) { Text(SpendingStrings.EDIT) } },
    ) { padding ->
        if (expense == null) {
            val m = Modifier.padding(padding)
            EmptyState(TillrollIcons.Expenses, SpendingStrings.GONE_TITLE, SpendingStrings.GONE_BODY, m)
            return@ScreenScaffold
        }
        val category = expense.categoryId?.let { id -> categories.firstOrNull { it.id == id } }
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics(mergeDescendants = true) {}) {
                AmountText(expense.amount.display(), style = MaterialTheme.typography.displaySmall)
                Text(
                    expense.merchant.ifBlank { SpendingStrings.NO_SHOP },
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            if (expense.status == ExpenseStatus.DRAFT) {
                DraftCard(expense.categoryId ?: suggested, categories, suggestionReady, onConfirm)
            }
            Field(SpendingStrings.DATE, expense.occurrence.date.display())
            expense.converted?.let { Field(SpendingStrings.BILLED_AS, it.display()) }
            if (expense.status == ExpenseStatus.CONFIRMED) {
                Field(SpendingStrings.CATEGORY, category?.name ?: SpendingStrings.NO_CATEGORY)
            }
            account?.let { Field(SpendingStrings.ACCOUNT, SpendingStrings.account(it.name, it.kind)) }
            Field(SpendingStrings.SOURCE, SpendingStrings.source(expense.source))
            expense.reimbursement?.let { r ->
                Field(SpendingStrings.WORK_EXPENSE, SpendingStrings.reimbursement(r.status))
                r.reimbursed?.let { Field(SpendingStrings.REIMBURSED, it.display()) }
            }
            expense.returnBy?.let { Field(SpendingStrings.RETURN_BY, it.display()) }
            expense.warrantyUntil?.let { Field(SpendingStrings.WARRANTY_UNTIL, it.display()) }
            if (expense.note.isNotBlank()) Field(SpendingStrings.NOTE, expense.note)
            if (attachments.isNotEmpty()) {
                SectionHeader(SpendingStrings.ATTACHMENTS)
                attachments.forEach { file ->
                    key(file.sha256) {
                        AttachmentItem(
                            title = ExpenseStrings.file(file.kind, file.mimeType, file.sizeBytes),
                            load = { page, maxPixels -> preview(file, page, maxPixels) },
                        )
                    }
                }
            }
            OutlinedButton(
                onClick = { confirmDelete = true },
                modifier = Modifier.padding(16.dp).heightIn(min = 48.dp),
            ) { Text(SpendingStrings.DELETE_EXPENSE) }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(SpendingStrings.DELETE_CONFIRM_TITLE) },
            text = { Text(SpendingStrings.DELETE_CONFIRM_BODY) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text(SpendingStrings.DELETE) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(SpendingStrings.CANCEL) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DraftCard(
    initial: CategoryId?,
    categories: List<Category>,
    ready: Boolean,
    onConfirm: (CategoryId?) -> Unit,
) {
    // The user's own tap wins over a suggestion that loads after it; until the first tap, the suggestion shows.
    var tapped by remember { mutableStateOf<Tap?>(null) }
    val picked = tapped?.category ?: initial.takeIf { tapped == null }
    val choices = categories.filter { !it.archived || it.id == initial }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(SpendingStrings.DRAFT_NOTICE, style = MaterialTheme.typography.bodyMedium)
            if (choices.isNotEmpty()) {
                Text(SpendingStrings.CATEGORY, style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    choices.forEach { category ->
                        FilterChip(
                            selected = picked == category.id,
                            // Tapping the picked category again clears it: no category is a choice too.
                            onClick = { tapped = Tap(if (picked == category.id) null else category.id) },
                            label = { Text(category.name) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }
            Button(onClick = { onConfirm(picked) }, Modifier.heightIn(min = 48.dp), enabled = ready) {
                Text(SpendingStrings.CONFIRM)
            }
        }
    }
}

/** A category chosen by tapping; [category] null: the user cleared it. */
private class Tap(
    val category: CategoryId?,
)

@Composable
private fun Field(
    label: String,
    value: String,
) {
    ListItem(overlineContent = { Text(label) }, headlineContent = { Text(value) })
}
