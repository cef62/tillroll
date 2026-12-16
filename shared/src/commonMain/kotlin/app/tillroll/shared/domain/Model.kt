package app.tillroll.shared.domain

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** Where an expense came from. A scan linked to a Google Pay draft keeps [GOOGLE_PAY] and gains an attachment. */
@Serializable
enum class Source { MANUAL, SCAN, GOOGLE_PAY }

/** Drafts are created by capture (Google Pay) and wait for the user to confirm them. */
@Serializable
enum class ExpenseStatus { DRAFT, CONFIRMED }

@Serializable
enum class ReimbursementStatus { TO_CLAIM, CLAIMED, REIMBURSED }

/** A work expense to be paid back. [reimbursed] is what came back, which can differ in amount and currency. */
@Serializable
data class Reimbursement(
    val status: ReimbursementStatus,
    val reimbursed: Money?,
)

/**
 * One payment.
 *
 * [amount] is what was charged, in the currency of the transaction, as the receipt or notification shows it. Totals
 * use it, per currency. [converted] is the same payment in the account's currency when the two differ, e.g. a USD
 * 1741.47 charge billed as EUR 1656.83 to a euro card; it is informational and never added to totals (ADR 0050).
 * [sourceRef] is the source's own key, used to skip duplicates (for Google Pay, `wallet:<notification key>:<post
 * time millis>`, ADR 0030); it is unique per [source].
 */
@Serializable
data class Expense(
    val id: ExpenseId,
    val amount: Money,
    val converted: Money?,
    val occurrence: Occurrence,
    val merchant: String,
    val categoryId: CategoryId?,
    val accountId: AccountId?,
    val source: Source,
    val sourceRef: String?,
    val status: ExpenseStatus,
    val note: String,
    val reimbursement: Reimbursement?,
    val returnBy: LocalDate?,
    val warrantyUntil: LocalDate?,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    init {
        require(converted == null || converted.currency != amount.currency) {
            "converted amount must be in another currency than $amount"
        }
        require(sourceRef == null || sourceRef.isNotBlank()) { "blank sourceRef" }
        returnBy?.let(::requireYear)
        warrantyUntil?.let(::requireYear)
        requireMillis(createdAt)
        requireMillis(updatedAt)
        require(updatedAt >= createdAt) { "updatedAt $updatedAt before createdAt $createdAt" }
    }
}

@Serializable
data class Category(
    val id: CategoryId,
    val name: String,
    /** ARGB colour, e.g. `0xFF4CAF50`; null uses the theme's default. */
    val color: Long?,
    val archived: Boolean,
) {
    init {
        require(name.isNotBlank()) { "blank category name" }
        require(color == null || color in 0..0xFFFFFFFFL) { "colour is not ARGB: $color" }
    }
}

@Serializable
enum class AccountKind { CARD, CASH, BANK, OTHER }

/**
 * A card, cash or bank account. [walletLabel] is the card nickname Google Wallet prints in its notification
 * (`€33.50 with <nickname>`, ADR 0030), used to pick the account of a captured payment.
 */
@Serializable
data class Account(
    val id: AccountId,
    val name: String,
    val kind: AccountKind,
    val currency: Currency,
    val walletLabel: String?,
    val archived: Boolean,
) {
    init {
        require(name.isNotBlank()) { "blank account name" }
        require(walletLabel == null || walletLabel.isNotBlank()) { "blank wallet label" }
    }
}

/** What a file proves: a till receipt, an invoice (needed for reimbursement), or another proof such as a policy. */
@Serializable
enum class AttachmentKind { RECEIPT, INVOICE, PROOF, OTHER }

/** A file attached to an expense. Its bytes live in the attachment store; [sha256] checks them on read and import. */
@Serializable
data class Attachment(
    val id: AttachmentId,
    val expenseId: ExpenseId,
    val kind: AttachmentKind,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val addedAt: Instant,
) {
    init {
        require(mimeType in EXTENSIONS) { "unsupported type $mimeType" }
        require(sizeBytes > 0) { "empty attachment" }
        require(Regex("[0-9a-f]{64}").matches(sha256)) { "sha256 must be 64 lowercase hex digits" }
        requireMillis(addedAt)
    }

    val extension: String get() = EXTENSIONS.getValue(mimeType)

    companion object {
        val EXTENSIONS = mapOf("image/jpeg" to "jpg", "image/png" to "png", "application/pdf" to "pdf")
    }
}

/**
 * A monthly limit in one currency, for one category or, with no category, for all spending. Each currency has its
 * own limit and its own total; nothing is converted (ADR 0050). One budget per category and currency.
 */
@Serializable
data class Budget(
    val id: BudgetId,
    val categoryId: CategoryId?,
    val monthlyLimit: Money,
) {
    init {
        require(monthlyLimit.minor > 0) { "limit must be positive: $monthlyLimit" }
    }
}
