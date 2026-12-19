package app.tillroll.spending

import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.toMillis
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * One expense, updated whenever it changes; null once it is gone. The repository has no per-id stream, so this
 * follows the expense's month and looks it up again when it leaves that month (its date was edited, or it was
 * deleted).
 */
fun observeExpense(
    expenses: ExpenseRepository,
    id: ExpenseId,
): Flow<Expense?> =
    flow {
        var current = expenses.get(id)
        emit(current)
        while (current != null) {
            expenses
                .observeMonth(current.occurrence.month)
                .map { list -> list.firstOrNull { it.id == id } }
                .takeWhile { it != null }
                .collect {
                    current = it
                    emit(it)
                }
            current = expenses.get(id)
            emit(current)
        }
    }.distinctUntilChanged()

/**
 * Confirms the draft [id] with the category the user picked (null: none). Reads the stored copy first, so a change
 * made meanwhile (capture adding an account, another edit) is kept; an expense already confirmed or gone is left as
 * it is. Read and save run as one write, so a delete meanwhile is never undone. Returns whether it confirmed.
 */
suspend fun confirmDraft(
    expenses: AlertingExpenses,
    id: ExpenseId,
    categoryId: CategoryId?,
    now: Instant = Clock.System.now(),
): Boolean =
    expenses.update(id) { stored ->
        // A phone clock set back must not give updatedAt before createdAt, which the domain refuses.
        stored.takeIf { it.status == ExpenseStatus.DRAFT }?.let {
            it.copy(
                status = ExpenseStatus.CONFIRMED,
                categoryId = categoryId,
                updatedAt = maxOf(now.toMillis(), it.updatedAt),
            )
        }
    }
