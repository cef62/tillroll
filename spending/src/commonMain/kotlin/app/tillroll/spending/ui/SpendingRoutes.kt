package app.tillroll.spending.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.BudgetRepository
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.CategoryRepository
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.newId
import app.tillroll.shared.ui.components.PreviewRenderer
import app.tillroll.spending.AlertingExpenses
import app.tillroll.spending.CategoryLearner
import app.tillroll.spending.MonthSummary
import app.tillroll.spending.budgetStatuses
import app.tillroll.spending.confirmDraft
import app.tillroll.spending.limitSave
import app.tillroll.spending.observeExpense
import app.tillroll.spending.observeMonthSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

// The screens wired to the repositories. The Android app fills the shell's slots with these once the store is open
// (step 2Z, ADR 0150); the screens themselves stay stateless for tests.

/**
 * A month that survives configuration changes, starting at [today]'s, and a function that moves it by a number of
 * months. Months are counted from year 0, so moving is plain arithmetic and the value is saveable.
 */
@Composable
private fun rememberMonth(today: LocalDate): Pair<YearMonth, (Int) -> Unit> {
    var index by rememberSaveable { mutableIntStateOf(today.year * 12 + today.month.ordinal) }
    return YearMonth(index / 12, index % 12 + 1) to { step: Int -> index += step }
}

/** The month view, starting at [today]'s month. The shown month survives configuration changes. */
@Composable
fun OverviewRoute(
    today: LocalDate,
    expenses: ExpenseRepository,
    categories: CategoryRepository,
    budgets: BudgetRepository,
) {
    val (month, move) = rememberMonth(today)
    val summary by remember(month) { observeMonthSummary(month, expenses, categories, budgets) }
        .collectAsState(null)
    val allCategories by remember { categories.observeAll() }.collectAsState(emptyList())
    MonthScreen(
        summary = summary?.takeIf { it.month == month } ?: MonthSummary(month, emptyList(), emptyList()),
        categories = allCategories,
        onPrevious = { move(-1) },
        onNext = { move(1) },
    )
}

/** The Expenses tab: drafts from every month, then [today]'s month's confirmed expenses; the month can move. */
@Composable
fun ExpensesRoute(
    today: LocalDate,
    expenses: ExpenseRepository,
    categories: CategoryRepository,
    onOpen: (ExpenseId) -> Unit,
    onAdd: () -> Unit,
    onScan: () -> Unit,
) {
    val (month, move) = rememberMonth(today)
    val drafts by remember { expenses.observeDrafts() }.collectAsState(emptyList())
    // Paired with its month, so a list still loading after a month change never shows under the new month's title.
    val confirmed by remember(month) {
        expenses.observeMonth(month).map { list -> month to list.filter { it.status == ExpenseStatus.CONFIRMED } }
    }.collectAsState(null)
    val allCategories by remember { categories.observeAll() }.collectAsState(emptyList())
    ExpensesScreen(
        month = month,
        drafts = drafts,
        confirmed = confirmed?.takeIf { it.first == month }?.second.orEmpty(),
        categories = allCategories,
        onPrevious = { move(-1) },
        onNext = { move(1) },
        onOpen = { onOpen(it.id) },
        onAdd = onAdd,
        onScan = onScan,
    )
}

/** Wraps a loaded value, so "not loaded yet" (null wrapper) differs from "loaded, gone" (null value). */
private class Loaded<T>(
    val value: T,
)

/**
 * One expense, kept up to date. Confirm and delete run in [writes], the app's scope, so leaving the screen right away
 * does not cancel them; [onClose] runs after a delete is queued, never before the user asked for it.
 */
@Composable
fun ExpenseDetailRoute(
    id: ExpenseId,
    expenses: AlertingExpenses,
    attachments: AttachmentRepository,
    categories: CategoryRepository,
    accounts: AccountRepository,
    writes: CoroutineScope,
    previews: PreviewRenderer,
    onEdit: () -> Unit,
    onClose: () -> Unit,
) {
    val loaded by remember(id) { observeExpense(expenses, id).map { Loaded(it) } }.collectAsState(null)
    val expense: Expense? = loaded?.value
    val allCategories by remember { categories.observeAll() }.collectAsState(emptyList())
    val account by produceState<Account?>(null, expense?.accountId) {
        value = expense?.accountId?.let { accounts.get(it) }
    }
    val files by produceState(emptyList(), id, expense?.updatedAt) { value = attachments.list(id) }
    // Only a draft needs one; learned from every confirmed expense (ADR 0100). Wrapped, so the screen knows when
    // it has loaded.
    val suggestion by produceState<Loaded<CategoryId?>?>(null, expense?.merchant, expense?.status) {
        // Back to "loading" on every restart: a stale answer must not enable Confirm early.
        value = null
        if (expense == null) return@produceState
        val draft = expense?.takeIf { it.status == ExpenseStatus.DRAFT && it.categoryId == null }
        val learned = draft?.let { CategoryLearner.learn(expenses.all(), categories.observeAll().first()) }
        value = Loaded(draft?.let { learned?.suggest(it.merchant) })
    }
    if (loaded == null) return
    ExpenseDetailScreen(
        expense = expense,
        categories = allCategories,
        account = account,
        attachments = files,
        suggested = suggestion?.value,
        suggestionReady = suggestion != null,
        onBack = onClose,
        onEdit = onEdit,
        onConfirm = { category -> writes.launch { confirmDraft(expenses, id, category) } },
        onDelete = {
            writes.launch { expenses.delete(id) }
            onClose()
        },
        preview = { file, page, maxPixels ->
            attachments.read(file.id)?.let { previews.render(it, file.mimeType, page, maxPixels) }
        },
    )
}

// One limit write at a time, each planned on the stored budgets, never on a screen snapshot that may not have loaded
// yet: otherwise two saves could give one category and currency two ids, which the repository refuses. Process-wide,
// like the writes scope, so a rotation or a new visit to the tab cannot start a second lock.
private val limitWrites = Mutex()
private val categoryWrites = Mutex()

/**
 * The Budgets tab for [today]'s month. Writes run in [writes], a scope that outlives this screen (the app's), so
 * leaving the tab right after Save does not cancel a write whose dialog has already closed.
 */
@Composable
fun LimitsRoute(
    today: LocalDate,
    expenses: ExpenseRepository,
    categories: CategoryRepository,
    budgets: BudgetRepository,
    writes: CoroutineScope,
) {
    val month = today.yearMonth
    val allCategories by remember { categories.observeAll() }.collectAsState(emptyList())
    val statuses by remember(month) {
        combine(expenses.observeMonth(month), budgets.observeAll()) { e, b -> budgetStatuses(month, e, b) }
    }.collectAsState(emptyList())
    LimitsScreen(
        month = month,
        statuses = statuses,
        categories = allCategories,
        onSaveLimit = { editing, categoryId, limit ->
            writes.launch {
                limitWrites.withLock {
                    val (save, delete) = limitSave(budgets.observeAll().first(), editing, categoryId, limit)
                    // Update first, delete second: if the process dies in between, a merge leaves an extra limit to
                    // delete, never a lost one. The frozen repository has no transaction across the two.
                    budgets.upsert(save)
                    delete?.let { budgets.delete(it) }
                }
            }
        },
        onDeleteLimit = { writes.launch { limitWrites.withLock { budgets.delete(it) } } },
        // Each change reads the stored category first, so archiving right after a rename keeps the new name.
        onSaveCategory = { editing, name ->
            writes.launch {
                categoryWrites.withLock {
                    if (editing == null) {
                        categories.upsert(Category(CategoryId(newId()), name, null, archived = false))
                    } else {
                        categories.get(editing.id)?.let { categories.upsert(it.copy(name = name)) }
                    }
                }
            }
        },
        onArchiveCategory = { category ->
            writes.launch {
                categoryWrites.withLock {
                    categories.get(category.id)?.let { categories.upsert(it.copy(archived = true)) }
                }
            }
        },
    )
}
