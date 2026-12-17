package app.tillroll.spending

import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetId
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Source
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

// Invented test data, no real purchases.
val rome = TimeZone.of("Europe/Rome")
val newYork = TimeZone.of("America/New_York")

val groceries = Category(CategoryId("groceries"), "Groceries", null, archived = false)
val dining = Category(CategoryId("dining"), "Dining", null, archived = false)
val travel = Category(CategoryId("travel"), "Travel", null, archived = false)

fun eur(decimal: String) = Money.parse(decimal, Currency.EUR)

fun usd(decimal: String) = Money.parse(decimal, Currency.USD)

private var nextId = 0

fun expense(
    amount: Money,
    category: Category? = null,
    merchant: String = "Shop",
    occurrence: Occurrence = Occurrence(LocalDate(2026, 12, 10), null, rome),
    status: ExpenseStatus = ExpenseStatus.CONFIRMED,
    updatedAt: String = "2026-12-10T10:00:00Z",
    id: String = "e${nextId++}",
): Expense =
    Expense(
        id = ExpenseId(id),
        amount = amount,
        converted = null,
        occurrence = occurrence,
        merchant = merchant,
        categoryId = category?.id,
        accountId = null,
        source = Source.MANUAL,
        sourceRef = null,
        status = status,
        note = "",
        reimbursement = null,
        returnBy = null,
        warrantyUntil = null,
        createdAt = Instant.parse("2026-01-01T00:00:00Z"),
        updatedAt = Instant.parse(updatedAt),
    )

fun budget(
    limit: Money,
    category: Category? = null,
    id: String = "b-${category?.id ?: "all"}-${limit.currency}",
) = Budget(BudgetId(id), category?.id, limit)
