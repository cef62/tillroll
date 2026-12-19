package app.tillroll.data

import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor

/** Schema v1 (ADR 0052). Exported to `data/schemas/`; every version change needs a migration and its test. */
@Database(
    entities = [
        ExpenseEntity::class,
        AttachmentEntity::class,
        CategoryEntity::class,
        AccountEntity::class,
        BudgetEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@ConstructedBy(TillrollDbConstructor::class)
abstract class TillrollDb : RoomDatabase() {
    abstract fun expenses(): ExpenseDao

    abstract fun attachments(): AttachmentDao

    abstract fun categories(): CategoryDao

    abstract fun accounts(): AccountDao

    abstract fun budgets(): BudgetDao
}

// The Room compiler generates the `actual` implementations.
@Suppress("KotlinNoActualForExpect")
expect object TillrollDbConstructor : RoomDatabaseConstructor<TillrollDb> {
    override fun initialize(): TillrollDb
}
