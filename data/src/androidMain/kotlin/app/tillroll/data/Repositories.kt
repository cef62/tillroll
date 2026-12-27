package app.tillroll.data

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.plusMonth
import java.security.MessageDigest
import kotlin.time.Duration
import kotlin.time.Instant

internal class RoomExpenseRepository(
    private val db: TillrollDb,
    private val vault: AttachmentVault,
    private val files: Mutex,
) : ExpenseRepository {
    private val dao = db.expenses()

    override fun observeMonth(month: YearMonth) =
        dao
            .observeBetween(month.firstDay.toString(), month.plusMonth().firstDay.toString())
            .map { rows -> rows.map { it.toDomain() } }

    override fun observeDrafts() = dao.observeDrafts().map { rows -> rows.map { it.toDomain() } }

    override suspend fun get(id: ExpenseId) = dao.get(id.value)?.toDomain()

    override suspend fun all() = dao.all().map { it.toDomain() }

    override suspend fun withReminderFrom(from: LocalDate) = dao.withReminderFrom(from.toString()).map { it.toDomain() }

    override suspend fun findBySourceRef(
        source: Source,
        ref: String,
    ) = dao.bySourceRef(source.name, ref)?.toDomain()

    override suspend fun findNear(
        amount: Money,
        at: Instant,
        window: Duration,
    ) = dao
        .near(
            amount.minor,
            amount.currency.name,
            (at - window).toEpochMilliseconds(),
            (at + window).toEpochMilliseconds(),
        ).map { it.toDomain() }

    override suspend fun upsert(expense: Expense) = dao.upsert(expense.toEntity())

    override suspend fun delete(id: ExpenseId) =
        files.withLock {
            val ids = db.attachments().forExpense(id.value).map { it.id }
            // Rows first (attachments cascade), files after: a crash in between leaves unreachable encrypted files,
            // never a row whose file is gone. ponytail: no sweep of such orphans yet; add one if they show up.
            dao.delete(id.value)
            withContext(Dispatchers.IO) { ids.forEach(vault::delete) }
        }
}

internal fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

internal class RoomAttachmentRepository(
    db: TillrollDb,
    private val vault: AttachmentVault,
    private val files: Mutex,
) : AttachmentRepository {
    private val dao = db.attachments()

    override suspend fun list(expenseId: ExpenseId) = dao.forExpense(expenseId.value).map { it.toDomain() }

    override suspend fun add(
        attachment: Attachment,
        input: ByteArray,
    ) {
        // A private copy: the caller's array could change between the hash check and the encryption.
        val bytes = input.copyOf()
        require(bytes.size.toLong() == attachment.sizeBytes) { "size ${bytes.size} != ${attachment.sizeBytes}" }
        require(sha256(bytes) == attachment.sha256) { "SHA-256 does not match the bytes" }
        val id = attachment.id.value
        files.withLock {
            // Checked before the file is touched: overwriting and then removing it would destroy the existing one.
            require(dao.get(id) == null) { "attachment $id exists" }
            withContext(Dispatchers.IO) { vault.put(id, bytes) }
            try {
                dao.insert(attachment.toEntity())
            } catch (e: Throwable) {
                // No row means nobody can reach the file: remove it so a failed add leaves nothing behind.
                withContext(Dispatchers.IO) { vault.delete(id) }
                throw e
            }
        }
    }

    // Under the lock too, so a concurrent delete gives null rather than "file missing". ponytail: reads queue behind
    // each other; fine for a few receipts at a time, use a read-write lock if a gallery ever loads many at once.
    override suspend fun read(id: AttachmentId): ByteArray? =
        files.withLock {
            val row = dao.get(id.value) ?: return@withLock null
            // The hash too: screens read from the main thread, and a file can be 20 MB.
            withContext(Dispatchers.IO) {
                val bytes = checkNotNull(vault.get(row.id)) { "file of attachment $id is missing" }
                check(sha256(bytes) == row.sha256) { "attachment $id does not match its SHA-256" }
                bytes
            }
        }

    override suspend fun delete(id: AttachmentId) =
        files.withLock {
            dao.delete(id.value)
            withContext(Dispatchers.IO) { vault.delete(id.value) }
        }
}

internal class RoomCategoryRepository(
    db: TillrollDb,
) : CategoryRepository {
    private val dao = db.categories()

    override fun observeAll() = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun get(id: CategoryId) = dao.get(id.value)?.toDomain()

    override suspend fun upsert(category: Category) = dao.upsert(category.toEntity())
}

internal class RoomAccountRepository(
    db: TillrollDb,
) : AccountRepository {
    private val dao = db.accounts()

    override fun observeAll() = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun get(id: AccountId) = dao.get(id.value)?.toDomain()

    override suspend fun findByWalletLabel(label: String) = dao.byWalletLabel(label)?.toDomain()

    override suspend fun upsert(account: Account) = dao.upsert(account.toEntity())
}

internal class RoomBudgetRepository(
    db: TillrollDb,
) : BudgetRepository {
    private val dao = db.budgets()

    override fun observeAll() = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun upsert(budget: Budget) = dao.upsert(budget.toEntity())

    override suspend fun delete(id: BudgetId) = dao.delete(id.value)
}
