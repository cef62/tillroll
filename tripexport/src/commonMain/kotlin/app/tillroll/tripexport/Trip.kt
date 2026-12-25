package app.tillroll.tripexport

import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.CategoryRepository
import app.tillroll.shared.domain.ExpenseRepository
import kotlinx.datetime.LocalDate

/** What one export works on: the selected rows with their category, account and attachments. */
data class Trip(
    val rows: List<TripRow>,
    val attachments: List<Pair<TripRow, List<Attachment>>>,
    val draftsLeftOut: Int,
) {
    val receiptCount: Int get() = attachments.sumOf { it.second.size }
}

/** Reads the trip from the store over the frozen repository interfaces (ADR 0050). */
suspend fun loadTrip(
    expenses: ExpenseRepository,
    categories: CategoryRepository,
    accounts: AccountRepository,
    attachments: AttachmentRepository,
    from: LocalDate,
    to: LocalDate,
): Trip {
    val selection = select(expenses.all(), from, to)
    val rows =
        selection.expenses.map { e ->
            TripRow(e, e.categoryId?.let { categories.get(it)?.name }, e.accountId?.let { accounts.get(it)?.kind })
        }
    return Trip(rows, rows.map { it to attachments.list(it.expense.id) }, selection.draftsLeftOut)
}
