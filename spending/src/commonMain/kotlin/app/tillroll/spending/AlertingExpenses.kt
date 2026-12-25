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
 * A budget whose level fell with a write (a delete, an edit, a scan save rolled back after its photo failed) goes to
 * [onLowered], so an alert raised by a write that no longer stands can be withdrawn.
 *
 * Alerts are best effort: when reading the month before or after the save fails, or a callback throws, the save
 * still stands and no alert is shown. Writes through one instance run one at a time, so two saves in a row never
 * both compare against the same "before" and alert twice.
 */
class AlertingExpenses(
    private val delegate: ExpenseRepository,
    private val budgets: BudgetRepository,
    private val onLowered: suspend (List<BudgetStatus>) -> Unit = {},
    private val onRaised: suspend (List<BudgetStatus>) -> Unit,
) : ExpenseRepository by delegate {
    private val saves = Mutex()

    override suspend fun upsert(expense: Expense) =
        saves.withLock { tracked(expense.id, expense.occurrence.month) { delegate.upsert(expense) } }

    override suspend fun delete(id: ExpenseId) = saves.withLock { tracked(id, null) { delegate.delete(id) } }

    /**
     * Reads [id], and saves what [change] makes of it, in one step with every other write through this instance: a
     * delete cannot land between the read and the save and have the save bring the expense back. [change] returns
     * null to leave it as it is. Returns whether it saved; false also when [id] is gone.
     */
    suspend fun update(
        id: ExpenseId,
        change: (Expense) -> Expense?,
    ): Boolean =
        saves.withLock {
            val next = delegate.get(id)?.let(change) ?: return@withLock false
            tracked(id, next.occurrence.month) { delegate.upsert(next) }
            true
        }

    // Called under [saves], so the stored month read here is still the stored month when the write runs. It differs
    // from the new one when an edit moves the expense: moving a refund out of a month raises that month's spending.
    private suspend fun tracked(
        id: ExpenseId,
        month: YearMonth?,
        write: suspend () -> Unit,
    ) {
        val stored = bestEffort { delegate.get(id) }?.occurrence?.month
        val before = setOfNotNull(month, stored).associateWith { bestEffort { statuses(it) } }
        write()
        val changes =
            before.mapNotNull { (month, was) -> was?.let { w -> bestEffort { statuses(month) }?.let { w to it } } }
        val raised = changes.flatMap { (was, now) -> raisedAlerts(was, now) }
        val lowered = changes.flatMap { (was, now) -> raisedAlerts(now, was) }.map { it.budget.id }.toSet()
        if (lowered.isNotEmpty()) {
            bestEffort {
                onLowered(
                    changes.flatMap { it.second }.filter { it.budget.id in lowered },
                )
            }
        }
        if (raised.isNotEmpty()) bestEffort { onRaised(raised) }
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
