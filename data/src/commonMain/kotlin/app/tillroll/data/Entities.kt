package app.tillroll.data

import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

// Database schema v1 (ADR 0052). Columns are plain SQLite types so the schema reads without the app: money as
// integer minor units plus an ISO code, dates as ISO `YYYY-MM-DD` text (sorts by date), instants as epoch
// milliseconds, enums by name. Categories and accounts are never deleted (archived instead), and an import may
// bring expenses before their categories, so expenses carry no foreign key to them.

@Entity(
    tableName = "expense",
    indices = [
        Index("date"),
        Index("at"),
        Index("status"),
        // Skips a second copy of the same Wallet notification. NULL refs never collide in SQLite.
        Index(value = ["source", "sourceRef"], unique = true),
    ],
)
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val amountMinor: Long,
    val currency: String,
    val convertedMinor: Long?,
    val convertedCurrency: String?,
    val date: String,
    val at: Long?,
    val zone: String,
    val merchant: String,
    val categoryId: String?,
    val accountId: String?,
    val source: String,
    val sourceRef: String?,
    val status: String,
    val note: String,
    val reimbursementStatus: String?,
    val reimbursedMinor: Long?,
    val reimbursedCurrency: String?,
    val returnBy: String?,
    val warrantyUntil: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "attachment",
    indices = [Index("expenseId")],
    foreignKeys = [
        ForeignKey(
            entity = ExpenseEntity::class,
            parentColumns = ["id"],
            childColumns = ["expenseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class AttachmentEntity(
    @PrimaryKey val id: String,
    val expenseId: String,
    val kind: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val addedAt: Long,
)

@Entity(tableName = "category")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val color: Long?,
    val archived: Boolean,
)

@Entity(tableName = "account")
data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    val kind: String,
    val currency: String,
    val walletLabel: String?,
    val archived: Boolean,
)

/** [categoryKey] is the category id, or "" for the overall limit, so SQLite's unique index covers both. */
@Entity(tableName = "budget", indices = [Index(value = ["categoryKey", "currency"], unique = true)])
data class BudgetEntity(
    @PrimaryKey val id: String,
    val categoryKey: String,
    val limitMinor: Long,
    val currency: String,
)
