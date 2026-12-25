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
    // Each distinct category and account is read once: a trip shares a few of them across many expenses.
    val names =
        selection.expenses
            .mapNotNull { it.categoryId }
            .distinct()
            .associateWith { categories.get(it)?.name }
    val kinds =
        selection.expenses
            .mapNotNull { it.accountId }
            .distinct()
            .associateWith { accounts.get(it)?.kind }
    val rows = selection.expenses.map { e -> TripRow(e, names[e.categoryId], kinds[e.accountId]) }
    return Trip(rows, rows.map { it to attachments.list(it.expense.id) }, selection.draftsLeftOut)
}
