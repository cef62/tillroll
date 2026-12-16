package app.tillroll.data

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

private const val NEWEST_FIRST = "ORDER BY date DESC, at DESC, createdAt DESC, id"

@Dao
abstract class ExpenseDao {
    @Query("SELECT * FROM expense WHERE date >= :from AND date < :until $NEWEST_FIRST")
    abstract fun observeBetween(
        from: String,
        until: String,
    ): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expense WHERE status = 'DRAFT' $NEWEST_FIRST")
    abstract fun observeDrafts(): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expense WHERE id = :id")
    abstract suspend fun get(id: String): ExpenseEntity?

    @Query("SELECT * FROM expense WHERE source = :source AND sourceRef = :ref")
    abstract suspend fun bySourceRef(
        source: String,
        ref: String,
    ): ExpenseEntity?

    @Query(
        "SELECT * FROM expense WHERE amountMinor = :minor AND currency = :currency AND at BETWEEN :from AND :to ORDER BY at",
    )
    abstract suspend fun near(
        minor: Long,
        currency: String,
        from: Long,
        to: Long,
    ): List<ExpenseEntity>

    @Query("SELECT * FROM expense $NEWEST_FIRST")
    abstract suspend fun all(): List<ExpenseEntity>

    // ISO dates compare as text.
    @Query("SELECT * FROM expense WHERE returnBy >= :from OR warrantyUntil >= :from $NEWEST_FIRST")
    abstract suspend fun withReminderFrom(from: String): List<ExpenseEntity>

    @Query("SELECT count(*) FROM expense")
    abstract suspend fun count(): Int

    @Insert
    abstract suspend fun insert(e: ExpenseEntity)

    @Update
    abstract suspend fun update(e: ExpenseEntity): Int

    /**
     * Not Room's @Upsert or REPLACE: @Upsert turns a unique-index conflict on another row into an update of a
     * missing id (a silent no-op), and REPLACE deletes the old row, which cascades to its attachments.
     */
    @Transaction
    open suspend fun upsert(e: ExpenseEntity) {
        if (update(e) == 0) insert(e)
    }

    @Query("DELETE FROM expense WHERE id = :id")
    abstract suspend fun delete(id: String)
}

@Dao
interface AttachmentDao {
    @Query("SELECT * FROM attachment WHERE expenseId = :expenseId ORDER BY addedAt, id")
    suspend fun forExpense(expenseId: String): List<AttachmentEntity>

    @Query("SELECT * FROM attachment WHERE id = :id")
    suspend fun get(id: String): AttachmentEntity?

    @Insert
    suspend fun insert(a: AttachmentEntity)

    @Query("DELETE FROM attachment WHERE id = :id")
    suspend fun delete(id: String)
}

// Categories and accounts have no unique index besides the primary key, so @Upsert is safe for them.
@Dao
interface CategoryDao {
    @Query("SELECT * FROM category ORDER BY archived, name, id")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM category WHERE id = :id")
    suspend fun get(id: String): CategoryEntity?

    @Upsert
    suspend fun upsert(c: CategoryEntity)
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM account ORDER BY archived, name, id")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM account WHERE id = :id")
    suspend fun get(id: String): AccountEntity?

    @Query("SELECT * FROM account WHERE walletLabel = :label AND NOT archived ORDER BY name, id LIMIT 1")
    suspend fun byWalletLabel(label: String): AccountEntity?

    @Upsert
    suspend fun upsert(a: AccountEntity)
}

@Dao
abstract class BudgetDao {
    @Query("SELECT * FROM budget ORDER BY categoryKey, currency")
    abstract fun observeAll(): Flow<List<BudgetEntity>>

    @Insert
    abstract suspend fun insert(b: BudgetEntity)

    @Update
    abstract suspend fun update(b: BudgetEntity): Int

    /** Same reason as [ExpenseDao.upsert]: a duplicate category and currency must fail, not vanish. */
    @Transaction
    open suspend fun upsert(b: BudgetEntity) {
        if (update(b) == 0) insert(b)
    }

    @Query("DELETE FROM budget WHERE id = :id")
    abstract suspend fun delete(id: String)
}
