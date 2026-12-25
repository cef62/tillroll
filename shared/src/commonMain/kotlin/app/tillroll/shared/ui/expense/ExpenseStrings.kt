package app.tillroll.shared.ui.expense

import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.ReimbursementStatus

// English only, like Strings; moves to Compose resources with them. Labels match the scan form's (step 2B).
object ExpenseStrings {
    const val ADD_TITLE = "Add expense"
    const val EDIT_TITLE = "Edit expense"
    const val CONFIRM_TITLE = "Confirm expense"
    const val LOADING = "Loading…"
    const val GONE = "This expense no longer exists."

    const val AMOUNT = "Amount"
    const val AMOUNT_ERROR = "Enter the amount paid, like 23.45"
    const val CURRENCY = "Currency"
    const val CONVERTED = "Charged to the card as (optional)"
    const val CONVERTED_ERROR = "Enter the amount in the other currency, like 21.57, or leave it empty"
    const val DATE = "Date"
    const val DATE_HINT = "YYYY-MM-DD"
    const val DATE_ERROR = "Enter a date like 2026-12-08"
    const val TIME = "Time (optional)"
    const val TIME_HINT = "HH:MM"
    const val TIME_ERROR = "Enter a time like 15:32, or leave it empty"
    const val SHOP = "Shop"
    const val SHOP_ERROR = "Enter the shop name"
    const val CATEGORY = "Category"
    const val NO_CATEGORY = "None"
    const val NEW_CATEGORY = "New category"
    const val NEW_CATEGORY_NAME = "Category name"
    const val ADD_CATEGORY = "Add"
    const val SUGGESTED = "Suggested from your past choices at this shop. Tap another to change it."
    const val PAID_WITH = "Paid with"
    const val CARD = "Card"
    const val CASH = "Cash"
    const val WORK = "Work expense, to be paid back"
    const val REIMBURSEMENT = "Reimbursement"
    const val NOTE = "Note (optional)"
    const val RETURN_BY = "Return by (optional)"
    const val WARRANTY = "Warranty until (optional)"
    const val OPTIONAL_DATE_ERROR = "Enter a date like 2027-01-14, or leave it empty"

    const val PROOFS = "Receipts and proofs"
    const val NO_PROOFS = "No file attached."
    const val REMOVE = "Remove"
    const val PICK_FAILED = "The file could not be read. Pick a JPEG, PNG or PDF under 20 MB."

    const val SAVE = "Save"
    const val SAVE_FAILED = "Could not save. Nothing was changed; try again."

    fun status(status: ReimbursementStatus) =
        when (status) {
            ReimbursementStatus.TO_CLAIM -> "To claim"
            ReimbursementStatus.CLAIMED -> "Claimed"
            ReimbursementStatus.REIMBURSED -> "Paid back"
        }

    fun kind(kind: AttachmentKind) =
        when (kind) {
            AttachmentKind.RECEIPT -> "Receipt"
            AttachmentKind.INVOICE -> "Invoice"
            AttachmentKind.PROOF -> "Other proof"
            AttachmentKind.OTHER -> "File"
        }

    fun addKind(kind: AttachmentKind) = "Add ${kind(kind).lowercase()}"

    /** `Receipt · JPEG · 240 KB` */
    fun file(
        kind: AttachmentKind,
        mimeType: String,
        bytes: Long,
    ): String {
        val type = mimeType.substringAfter('/').uppercase()
        val size = if (bytes < 1_000_000) "${(bytes + 999) / 1000} KB" else "${bytes / 100_000 / 10.0} MB"
        return "${kind(kind)} · $type · $size"
    }
}
