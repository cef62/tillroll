package app.tillroll.android.ui

import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountId
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetId
import app.tillroll.shared.domain.BudgetRepository
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.CategoryRepository
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Source
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.time.Duration
import kotlin.time.Instant

/** The five repositories in memory, observable like Room's, for UI tests of the wired screens. Newest first. */
class MemoryRepositories(
    expenses: List<Expense> = emptyList(),
    categories: List<Category> = emptyList(),
    budgets: List<Budget> = emptyList(),
    accounts: List<Account> = emptyList(),
    attachments: List<Attachment> = emptyList(),
) {
    val expenseRows = MutableStateFlow(expenses.associateBy { it.id })
    val categoryRows = MutableStateFlow(categories.associateBy { it.id })
    val budgetRows = MutableStateFlow(budgets.associateBy { it.id })
    val accountRows = MutableStateFlow(accounts.associateBy { it.id })
    val attachmentRows = MutableStateFlow(attachments.associateBy { it.id })

    private fun newestFirst(list: Collection<Expense>) =
        list.sortedWith(compareByDescending<Expense> { it.occurrence.date }.thenByDescending { it.createdAt })

    val expenses =
        object : ExpenseRepository {
            override fun observeMonth(month: YearMonth): Flow<List<Expense>> =
                expenseRows.map { rows -> newestFirst(rows.values.filter { it.occurrence.month == month }) }

            override fun observeDrafts(): Flow<List<Expense>> =
                expenseRows.map { rows -> newestFirst(rows.values.filter { it.status == ExpenseStatus.DRAFT }) }

            override suspend fun get(id: ExpenseId) = expenseRows.value[id]

            override suspend fun all() = expenseRows.value.values.toList()

            override suspend fun withReminderFrom(from: LocalDate) = emptyList<Expense>()

            override suspend fun findBySourceRef(
                source: Source,
                ref: String,
            ) = expenseRows.value.values.firstOrNull { it.source == source && it.sourceRef == ref }

            override suspend fun findNear(
                amount: Money,
                at: Instant,
                window: Duration,
            ) = emptyList<Expense>()

            override suspend fun upsert(expense: Expense) {
                expenseRows.value += expense.id to expense
            }

            override suspend fun delete(id: ExpenseId) {
                expenseRows.value -= id
                attachmentRows.value = attachmentRows.value.filterValues { it.expenseId != id }
            }
        }

    val attachments =
        object : AttachmentRepository {
            override suspend fun list(expenseId: ExpenseId) =
                attachmentRows.value.values.filter { it.expenseId == expenseId }

            override suspend fun add(
                attachment: Attachment,
                bytes: ByteArray,
            ) {
                attachmentRows.value += attachment.id to attachment
            }

            override suspend fun read(id: AttachmentId) = attachmentRows.value[id]?.let { byteArrayOf(1) }

            override suspend fun delete(id: AttachmentId) {
                attachmentRows.value -= id
            }
        }

    val categories =
        object : CategoryRepository {
            override fun observeAll() = categoryRows.map { it.values.sortedBy(Category::name) }

            override suspend fun get(id: CategoryId) = categoryRows.value[id]

            override suspend fun upsert(category: Category) {
                categoryRows.value += category.id to category
            }
        }

    val accounts =
        object : AccountRepository {
            override fun observeAll() = accountRows.map { it.values.toList() }

            override suspend fun get(id: AccountId) = accountRows.value[id]

            override suspend fun findByWalletLabel(label: String) =
                accountRows.value.values.firstOrNull { it.walletLabel == label && !it.archived }

            override suspend fun upsert(account: Account) {
                accountRows.value += account.id to account
            }
        }

    val budgets =
        object : BudgetRepository {
            override fun observeAll() = budgetRows.map { it.values.toList() }

            override suspend fun upsert(budget: Budget) {
                budgetRows.value += budget.id to budget
            }

            override suspend fun delete(id: BudgetId) {
                budgetRows.value -= id
            }
        }
}
