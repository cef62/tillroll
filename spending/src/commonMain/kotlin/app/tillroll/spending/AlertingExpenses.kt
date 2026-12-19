package app.tillroll.spending

import app.tillroll.shared.domain.BudgetRepository
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.YearMonth
import kotlin.coroutines.cancellation.CancellationException

/**
 * [ExpenseRepository] that reports the budgets whose alert level rose with each [upsert] (ADR 0101, 0150): every
 * saver (Google Pay capture, scan, the expense form, a quick confirm) gets the 80 % and 100 % alerts without calling
 * the budget logic itself. A [delete] is checked too: deleting a refund raises the month's spending. Reads pass
 * through.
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

    // The month the stored copy is in, which differs from the new one when an edit moves the expense: moving a
    // refund out of a month raises that month's spending.
    override suspend fun upsert(expense: Expense) =
        alerting(setOfNotNull(expense.occurrence.month, storedMonth(expense.id))) { delegate.upsert(expense) }

    override suspend fun delete(id: ExpenseId) = alerting(setOfNotNull(storedMonth(id))) { delegate.delete(id) }

    private suspend fun storedMonth(id: ExpenseId): YearMonth? = bestEffort { delegate.get(id) }?.occurrence?.month

    private suspend fun alerting(
        months: Set<YearMonth>,
        write: suspend () -> Unit,
    ) {
        saves.withLock {
            val before = months.associateWith { bestEffort { statuses(it) } }
            write()
            val raised =
                before.flatMap { (month, was) ->
                    was?.let { bestEffort { raisedAlerts(it, statuses(month)) } }.orEmpty()
                }
            if (raised.isNotEmpty()) bestEffort { onRaised(raised) }
        }
    }

    private suspend fun statuses(month: YearMonth): List<BudgetStatus> =
        budgetStatuses(month, delegate.observeMonth(month).first(), budgets.observeAll().first())

    private inline fun <T> bestEffort(block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
}
