package app.tillroll.backup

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
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Source
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import java.security.MessageDigest
import kotlin.time.Duration
import kotlin.time.Instant

fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
        "%02x".format(it)
    }

/** A folder in memory, with a write and delete log for the tests. */
class MapFolder : BackupFolder {
    val files = sortedMapOf<String, ByteArray>()
    val writes = mutableListOf<String>()
    val deletes = mutableListOf<String>()

    override fun list(): Map<String, Long?> =
        files
            .filterKeys { path ->
                val parts = path.split('/')
                parts.size == 1 || (parts.size == 3 && isLayoutFolder(0, parts[0]) && isLayoutFolder(1, parts[1]))
            }.mapValues { it.value.size.toLong() }

    override fun read(path: String) = files[path]?.copyOf()

    override fun write(
        path: String,
        bytes: ByteArray,
    ) {
        files[path] = bytes.copyOf()
        writes += path
    }

    override fun delete(path: String) {
        files.remove(path)
        deletes += path
    }

    fun text(path: String) = checkNotNull(files[path]) { "no $path" }.decodeToString()
}

/** The store's contract (ADR 0050) in memory: the checks the real one makes and import relies on. */
class FakeStore {
    val expenses = linkedMapOf<ExpenseId, Expense>()
    val attachments = linkedMapOf<AttachmentId, Pair<Attachment, ByteArray>>()
    val categories = linkedMapOf<CategoryId, Category>()
    val accounts = linkedMapOf<AccountId, Account>()
    val budgets = linkedMapOf<BudgetId, Budget>()

    val backup get() = Backup(expenseRepo, attachmentRepo, categoryRepo, accountRepo, budgetRepo)

    val expenseRepo =
        object : ExpenseRepository {
            override fun observeMonth(month: YearMonth): Flow<List<Expense>> = TODO()

            override fun observeDrafts(): Flow<List<Expense>> = TODO()

            override suspend fun get(id: ExpenseId) = expenses[id]

            override suspend fun all() = expenses.values.toList()

            override suspend fun withReminderFrom(from: LocalDate): List<Expense> = TODO()

            override suspend fun findBySourceRef(
                source: Source,
                ref: String,
            ): Expense? = TODO()

            override suspend fun findNear(
                amount: Money,
                at: Instant,
                window: Duration,
            ): List<Expense> = TODO()

            override suspend fun upsert(expense: Expense) {
                val clash =
                    expenses.values.any {
                        val sameRef = expense.sourceRef != null && it.sourceRef == expense.sourceRef
                        it.id != expense.id && it.source == expense.source && sameRef
                    }
                require(!clash) { "UNIQUE constraint failed: expense.source, expense.sourceRef" }
                expenses[expense.id] = expense
            }

            override suspend fun delete(id: ExpenseId) {
                expenses.remove(id)
                attachments.values.removeAll { it.first.expenseId == id }
            }
        }

    val attachmentRepo =
        object : AttachmentRepository {
            override suspend fun list(expenseId: ExpenseId) =
                attachments.values.map { it.first }.filter {
                    it.expenseId ==
                        expenseId
                }

            override suspend fun add(
                attachment: Attachment,
                bytes: ByteArray,
            ) {
                require(bytes.size.toLong() == attachment.sizeBytes) { "size ${bytes.size} != ${attachment.sizeBytes}" }
                require(sha256(bytes) == attachment.sha256) { "SHA-256 does not match the bytes" }
                require(attachment.expenseId in expenses) { "no expense ${attachment.expenseId}" }
                require(attachment.id !in attachments) { "attachment ${attachment.id} exists" }
                attachments[attachment.id] = attachment to bytes.copyOf()
            }

            override suspend fun read(id: AttachmentId) = attachments[id]?.second?.copyOf()

            override suspend fun delete(id: AttachmentId) {
                attachments.remove(id)
            }
        }

    val categoryRepo =
        object : CategoryRepository {
            override fun observeAll() = flowOf(categories.values.toList())

            override suspend fun get(id: CategoryId) = categories[id]

            override suspend fun upsert(category: Category) {
                categories[category.id] = category
            }
        }

    val accountRepo =
        object : AccountRepository {
            override fun observeAll() = flowOf(accounts.values.toList())

            override suspend fun get(id: AccountId) = accounts[id]

            override suspend fun findByWalletLabel(label: String): Account? = TODO()

            override suspend fun upsert(account: Account) {
                accounts[account.id] = account
            }
        }

    val budgetRepo =
        object : BudgetRepository {
            override fun observeAll() = flowOf(budgets.values.toList())

            override suspend fun upsert(budget: Budget) {
                val clash =
                    budgets.values.any {
                        val sameCurrency = it.monthlyLimit.currency == budget.monthlyLimit.currency
                        it.id != budget.id && it.categoryId == budget.categoryId && sameCurrency
                    }
                require(!clash) { "UNIQUE constraint failed: budget.categoryKey, budget.currency" }
                budgets[budget.id] = budget
            }

            override suspend fun delete(id: BudgetId) {
                budgets.remove(id)
            }
        }
}
