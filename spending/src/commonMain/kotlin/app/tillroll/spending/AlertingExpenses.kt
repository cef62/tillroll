package app.tillroll.spending

import app.tillroll.shared.domain.BudgetRepository
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * [ExpenseRepository] that reports the budgets whose alert level rose with each [upsert] (ADR 0101, 0150): every
 * saver (Google Pay capture, scan, the expense form, a quick confirm) gets the 80 % and 100 % alerts without calling
 * the budget logic itself. Reads and deletes pass through; a delete only lowers spending.
 *
 * Alerts are best effort: when reading the month before or after the save fails, or [onRaised] throws, the save
 * still stands and no alert is shown. Saves through one instance run one at a time, so two saves in a row never
 * both compare against the same "before" and alert twice.
 */
class AlertingExpenses(
    private val delegate: ExpenseRepository,
    private val budgets: BudgetRepository,
    private val onRaised: suspend (List<BudgetStatus>) -> Unit,
) : ExpenseRepository by delegate {
    private val saves = Mutex()

    override suspend fun upsert(expense: Expense) {
        saves.withLock {
            val before = bestEffort { statuses(expense) }
            delegate.upsert(expense)
            if (before != null) {
                bestEffort { raisedAlerts(before, statuses(expense)).takeIf { it.isNotEmpty() }?.let { onRaised(it) } }
            }
        }
    }

    private suspend fun statuses(expense: Expense): List<BudgetStatus> {
        val month = expense.occurrence.month
        return budgetStatuses(month, delegate.observeMonth(month).first(), budgets.observeAll().first())
    }

    private inline fun <T> bestEffort(block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
}
