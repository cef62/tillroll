package app.tillroll.shared.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.time.Duration
import kotlin.time.Instant

// Storage contract for the feature lanes, frozen in step 2.0a: changing it needs an ADR (ADR 0050).
// Implemented on Room 3 + SQLCipher in :data (ADR 0052).

interface ExpenseRepository {
    /** Expenses whose [Occurrence.date] is in [month], newest first. */
    fun observeMonth(month: YearMonth): Flow<List<Expense>>

    /** Drafts waiting for confirmation, newest first. */
    fun observeDrafts(): Flow<List<Expense>>

    suspend fun get(id: ExpenseId): Expense?

    /** Every expense, for export and import checks (step 2E). */
    suspend fun all(): List<Expense>

    /** Expenses whose return-by or warranty date is on or after [from], for reminders (step 2F). */
    suspend fun withReminderFrom(from: LocalDate): List<Expense>

    suspend fun findBySourceRef(
        source: Source,
        ref: String,
    ): Expense?

    /** Expenses of exactly [amount] whose [Occurrence.at] is within [window] of [at]: links a scan to a payment. */
    suspend fun findNear(
        amount: Money,
        at: Instant,
        window: Duration,
    ): List<Expense>

    /** Inserts or replaces by id. Fails if another expense has the same [Expense.source] and [Expense.sourceRef]. */
    suspend fun upsert(expense: Expense)

    /** Deletes the expense with its attachments. */
    suspend fun delete(id: ExpenseId)
}

interface AttachmentRepository {
    suspend fun list(expenseId: ExpenseId): List<Attachment>

    /**
     * Stores [bytes] encrypted. Fails, changing nothing, if their size or SHA-256 differ from [attachment], the
     * expense is missing, or an attachment with this id exists.
     */
    suspend fun add(
        attachment: Attachment,
        bytes: ByteArray,
    )

    /** The decrypted bytes, checked against the stored SHA-256; null if there is no such attachment. */
    suspend fun read(id: AttachmentId): ByteArray?

    suspend fun delete(id: AttachmentId)
}

/** Categories and accounts are archived, never deleted, so old expenses keep their links. */
interface CategoryRepository {
    fun observeAll(): Flow<List<Category>>

    suspend fun get(id: CategoryId): Category?

    suspend fun upsert(category: Category)
}

interface AccountRepository {
    fun observeAll(): Flow<List<Account>>

    suspend fun get(id: AccountId): Account?

    /** The active account whose [Account.walletLabel] equals [label], for a captured Google Pay payment. */
    suspend fun findByWalletLabel(label: String): Account?

    suspend fun upsert(account: Account)
}

interface BudgetRepository {
    fun observeAll(): Flow<List<Budget>>

    /** Inserts or replaces by id. Fails if another budget has the same category and currency. */
    suspend fun upsert(budget: Budget)

    suspend fun delete(id: BudgetId)
}
