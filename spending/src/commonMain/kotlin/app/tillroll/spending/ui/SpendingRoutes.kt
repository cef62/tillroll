package app.tillroll.spending.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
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

/** The Budgets tab for [today]'s month. */
@Composable
fun LimitsRoute(
    today: LocalDate,
    expenses: ExpenseRepository,
    categories: CategoryRepository,
    budgets: BudgetRepository,
) {
    val month = today.yearMonth
    val scope = rememberCoroutineScope()
    val allBudgets by remember { budgets.observeAll() }.collectAsState(emptyList())
    val allCategories by remember { categories.observeAll() }.collectAsState(emptyList())
    val statuses by remember(month) {
        combine(expenses.observeMonth(month), budgets.observeAll()) { e, b -> budgetStatuses(month, e, b) }
    }.collectAsState(emptyList())
    LimitsScreen(
        month = month,
        statuses = statuses,
        categories = allCategories,
        onSaveLimit = { editing, categoryId, limit ->
            val (save, delete) = limitSave(allBudgets, editing, categoryId, limit)
            scope.launch {
                budgets.upsert(save)
                delete?.let { budgets.delete(it) }
            }
        },
        onDeleteLimit = { scope.launch { budgets.delete(it) } },
        onSaveCategory = { editing, name ->
            val category = editing?.copy(name = name) ?: Category(CategoryId(newId()), name, null, archived = false)
            scope.launch { categories.upsert(category) }
        },
        onArchiveCategory = { scope.launch { categories.upsert(it.copy(archived = true)) } },
    )
}
