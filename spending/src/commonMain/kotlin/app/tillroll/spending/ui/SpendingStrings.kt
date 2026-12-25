package app.tillroll.spending.ui

import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.ReimbursementStatus
import app.tillroll.shared.domain.Source

// ponytail: English only, like shared ui/Strings.kt; both move to Compose resources when a second language comes.
internal object SpendingStrings {
    const val OVERVIEW = "Overview"
    const val BUDGETS = "Budgets"
    const val PREVIOUS_MONTH = "Previous month"
    const val NEXT_MONTH = "Next month"
    const val NO_SPENDING_BODY = "Google Pay payments and the receipts you scan show up here."
    const val NO_CATEGORY = "No category"
    const val ALL_SPENDING = "All spending"

    const val SET_LIMIT = "Set limit"
    const val EDIT_LIMIT = "Edit limit"
    const val NO_LIMITS = "No limits yet. Set a monthly limit for a category or for all spending."
    const val CATEGORY = "Category"
    const val CURRENCY = "Currency"
    const val MONTHLY_LIMIT = "Monthly limit"
    const val LIMIT_HINT = "For example 250 or 99.50"
    const val CATEGORIES = "Categories"
    const val ADD_CATEGORY = "Add category"
    const val EDIT_CATEGORY = "Edit category"
    const val NAME = "Name"
    const val SAVE = "Save"
    const val CANCEL = "Cancel"
    const val DELETE = "Delete"
    const val ARCHIVE = "Archive"

    fun noSpending(month: String) = "No spending in $month"

    fun limitsIn(month: String) = "Monthly limits · $month"

    fun expenses(count: Int) = if (count == 1) "1 expense" else "$count expenses"

    fun used(
        percent: Long,
        limit: String,
    ) = "$percent% of $limit"

    fun overallUsed(
        percent: Long,
        limit: String,
    ) = "$percent% of the $limit monthly limit"

    fun near(
        name: String,
        percent: Long,
        limit: String,
    ) = "$name: $percent% of the $limit limit used"

    fun over(
        name: String,
        spent: String,
        limit: String,
    ) = "$name: over the limit, $spent of $limit"

    fun currency(currency: Currency) =
        when (currency) {
            Currency.EUR -> "Euro (EUR)"
            Currency.USD -> "US dollar (USD)"
        }

    // Expenses list and detail (step 2Z, ADR 0150).
    const val EXPENSES = "Expenses"
    const val EXPENSE = "Expense"
    const val ADD_EXPENSE = "Add expense"
    const val SCAN_RECEIPT = "Scan receipt"
    const val TO_CONFIRM = "To confirm"
    const val NO_EXPENSES_BODY = "Add one by hand, or scan a receipt. Google Pay payments show up here to confirm."
    const val DRAFT = "Draft"
    const val WORK = "Work"
    const val EDIT = "Edit"
    const val CONFIRM = "Confirm"
    const val GONE_TITLE = "This expense no longer exists"
    const val GONE_BODY = "It was deleted."
    const val DRAFT_NOTICE =
        "Captured from a Google Pay notification. Check the amount and pick a category, then confirm."
    const val BILLED_AS = "Billed as"
    const val DATE = "Date"
    const val SHOP = "Shop"
    const val ACCOUNT = "Account"
    const val SOURCE = "Source"
    const val NOTE = "Note"
    const val WORK_EXPENSE = "Work expense"
    const val REIMBURSED = "Paid back"
    const val RETURN_BY = "Return by"
    const val WARRANTY_UNTIL = "Warranty until"
    const val ATTACHMENTS = "Proofs"
    const val NO_SHOP = "No shop name"
    const val DELETE_EXPENSE = "Delete expense"
    const val DELETE_CONFIRM_TITLE = "Delete this expense?"
    const val DELETE_CONFIRM_BODY =
        "The expense and its photos are deleted from this phone. A backup made before keeps them."

    fun noExpenses(month: String) = "No expenses in $month"

    fun source(source: Source) =
        when (source) {
            Source.MANUAL -> "Added by hand"
            Source.SCAN -> "Scanned receipt"
            Source.GOOGLE_PAY -> "Google Pay"
        }

    fun reimbursement(status: ReimbursementStatus) =
        when (status) {
            ReimbursementStatus.TO_CLAIM -> "To claim"
            ReimbursementStatus.CLAIMED -> "Claimed"
            ReimbursementStatus.REIMBURSED -> "Paid back"
        }

    fun account(
        name: String,
        kind: AccountKind,
    ) = when (kind) {
        AccountKind.CARD -> "$name (card)"
        AccountKind.CASH -> "$name (cash)"
        AccountKind.BANK -> "$name (bank)"
        AccountKind.OTHER -> name
    }

    fun attachment(kind: AttachmentKind) =
        when (kind) {
            AttachmentKind.RECEIPT -> "Receipt"
            AttachmentKind.INVOICE -> "Invoice"
            AttachmentKind.PROOF -> "Proof of payment"
            AttachmentKind.OTHER -> "File"
        }
}
