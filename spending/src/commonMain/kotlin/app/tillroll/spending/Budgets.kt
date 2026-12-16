package app.tillroll.spending

import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetId
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.newId
import kotlinx.datetime.YearMonth

/** How close a month's spending is to its limit: [NEAR] from 80 %, [OVER] from 100 % (ADR 0101). */
enum class AlertLevel { NONE, NEAR, OVER }

/** One budget in one month: what was spent against its limit, in the limit's currency only. */
data class BudgetStatus(
    val budget: Budget,
    val spent: Money,
) {
    init {
        require(spent.currency == budget.monthlyLimit.currency) { "spent $spent against ${budget.monthlyLimit}" }
    }

    val limit: Money get() = budget.monthlyLimit

    /** Whole percent used, rounded down, never below 0 (refunds can make a month negative). */
    val percent: Long get() = (spent.minor * 100 / limit.minor).coerceAtLeast(0)

    // Integer comparisons: both amounts are below 2^53, so times 100 stays far below Long's 2^63.
    val level: AlertLevel
        get() =
            when {
                spent.minor >= limit.minor -> AlertLevel.OVER
                spent.minor * 100 >= limit.minor * 80 -> AlertLevel.NEAR
                else -> AlertLevel.NONE
            }
}

/**
 * The status of every budget in [month]. An expense counts when its purchase date ([Expense.occurrence]) is in
 * [month], its charged amount is in the budget's currency, and its category matches (a budget without a category
 * counts everything). Drafts count: a captured Google Pay payment is money spent before it is confirmed.
 */
fun budgetStatuses(
    month: YearMonth,
    expenses: Iterable<Expense>,
    budgets: Iterable<Budget>,
): List<BudgetStatus> {
    val inMonth = expenses.filter { it.occurrence.month == month }
    return budgets.map { budget ->
        val currency = budget.monthlyLimit.currency
        val spent =
            inMonth
                .filter {
                    it.amount.currency == currency &&
                        (budget.categoryId == null || it.categoryId == budget.categoryId)
                }.fold(Money.zero(currency)) { sum, expense -> sum + expense.amount }
        BudgetStatus(budget, spent)
    }
}

/**
 * Budgets whose level rose between two readings of the same month, e.g. before and after saving an expense: each one
 * should alert once. A budget new in [after] alerts if it is already at 80 % or more.
 */
fun raisedAlerts(
    before: List<BudgetStatus>,
    after: List<BudgetStatus>,
): List<BudgetStatus> {
    val was = before.associate { it.budget.id to it.level }
    return after.filter { it.level > (was[it.budget.id] ?: AlertLevel.NONE) }
}

/**
 * What saving a limit writes, keeping one budget per category and currency (the repository refuses a second one).
 * Saving a new limit, or moving one to a category and currency that already have a limit, updates that existing
 * limit instead; a moved limit is then deleted. Returns the budget to upsert and the id to delete afterwards.
 */
fun limitSave(
    budgets: List<Budget>,
    editing: BudgetId?,
    categoryId: CategoryId?,
    limit: Money,
): Pair<Budget, BudgetId?> {
    val existing =
        budgets.firstOrNull {
            it.categoryId == categoryId && it.monthlyLimit.currency == limit.currency && it.id != editing
        }
    return when {
        existing != null -> existing.copy(monthlyLimit = limit) to editing
        else -> Budget(editing ?: BudgetId(newId()), categoryId, limit) to null
    }
}
