package app.tillroll.spending.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.tillroll.shared.domain.BudgetRepository
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.CategoryRepository
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.newId
import app.tillroll.spending.MonthSummary
import app.tillroll.spending.budgetStatuses
import app.tillroll.spending.limitSave
import app.tillroll.spending.observeMonthSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

// The screens wired to the repositories. The app shell calls these from its Overview and Budgets entries once it
// opens the store (step 2Z); the screens themselves stay stateless for tests.

/** The month view, starting at [today]'s month. The shown month survives configuration changes. */
@Composable
fun OverviewRoute(
    today: LocalDate,
    expenses: ExpenseRepository,
    categories: CategoryRepository,
    budgets: BudgetRepository,
) {
    // Months counted from year 0, so prev/next is plain arithmetic and the value is saveable.
    var index by rememberSaveable { mutableIntStateOf(today.year * 12 + today.month.ordinal) }
    val month = YearMonth(index / 12, index % 12 + 1)
    val summary by remember(month) { observeMonthSummary(month, expenses, categories, budgets) }
        .collectAsState(null)
    val allCategories by remember { categories.observeAll() }.collectAsState(emptyList())
    MonthScreen(
        summary = summary?.takeIf { it.month == month } ?: MonthSummary(month, emptyList(), emptyList()),
        categories = allCategories,
        onPrevious = { index-- },
        onNext = { index++ },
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
