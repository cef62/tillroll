package app.tillroll.spending

import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetRepository
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryRepository
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.Money
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.datetime.YearMonth

/** One bar of the dashboard: a category's spending in one currency; [category] null is "no category". */
data class CategorySpend(
    val category: Category?,
    val spent: Money,
    val budget: BudgetStatus?,
)

/** A month's spending in one currency. Currencies are never added together (ADR 0050). */
data class CurrencySpend(
    val total: Money,
    val count: Int,
    /** Largest first; a category with a limit but no spending is shown at zero. */
    val categories: List<CategorySpend>,
    /** The limit on all spending in this currency, if set. */
    val overall: BudgetStatus?,
)

/** What the dashboard shows for one month. */
data class MonthSummary(
    val month: YearMonth,
    /** In [Currency] order; a currency appears when it has expenses or a limit. */
    val currencies: List<CurrencySpend>,
    /** Budgets at 80 % or more, over-limit first. */
    val alerts: List<BudgetStatus>,
) {
    companion object {
        fun of(
            month: YearMonth,
            expenses: List<Expense>,
            categories: List<Category>,
            budgets: List<Budget>,
        ): MonthSummary {
            val inMonth = expenses.filter { it.occurrence.month == month }
            val statuses = budgetStatuses(month, inMonth, budgets)
            val byId = categories.associateBy { it.id }
            val currencies =
                Currency.entries.mapNotNull { currency ->
                    val spending = inMonth.filter { it.amount.currency == currency }
                    val limits = statuses.filter { it.limit.currency == currency }
                    if (spending.isEmpty() && limits.isEmpty()) return@mapNotNull null
                    // An id with no category (should not happen: categories are archived, never deleted) is "none".
                    val spentBy =
                        spending
                            .groupBy { it.categoryId?.let(byId::get) }
                            .mapValues { (_, list) -> list.fold(Money.zero(currency)) { sum, e -> sum + e.amount } }
                    val limited = limits.mapNotNull { it.budget.categoryId?.let(byId::get) }
                    val rows =
                        (spentBy.keys + limited).map { category ->
                            CategorySpend(
                                category,
                                spentBy[category] ?: Money.zero(currency),
                                limits.firstOrNull {
                                    it.budget.categoryId != null &&
                                        it.budget.categoryId == category?.id
                                },
                            )
                        }
                    CurrencySpend(
                        total = spending.fold(Money.zero(currency)) { sum, e -> sum + e.amount },
                        count = spending.size,
                        categories =
                            rows.sortedWith(
                                compareByDescending<CategorySpend> { it.spent.minor }
                                    .thenBy { it.category == null }
                                    .thenBy { it.category?.name },
                            ),
                        overall = limits.firstOrNull { it.budget.categoryId == null },
                    )
                }
            val alerts =
                statuses
                    .filter { it.level != AlertLevel.NONE }
                    .sortedWith(compareByDescending<BudgetStatus> { it.level }.thenByDescending { it.percent })
            return MonthSummary(month, currencies, alerts)
        }
    }
}

/** The dashboard of [month], updated whenever an expense, category or limit changes. */
fun observeMonthSummary(
    month: YearMonth,
    expenses: ExpenseRepository,
    categories: CategoryRepository,
    budgets: BudgetRepository,
): Flow<MonthSummary> =
    combine(expenses.observeMonth(month), categories.observeAll(), budgets.observeAll()) { e, c, b ->
        MonthSummary.of(month, e, c, b)
    }
