package app.tillroll.scan.ui

// English only, like :shared's Strings; moves to Compose resources with them.
internal object ScanStrings {
    const val TITLE = "Scan receipt"
    const val CONFIRM_TITLE = "Confirm receipt"
    const val READING = "Reading the receipt…"
    const val FAILED_TITLE = "The receipt could not be read"
    const val FAILED_BODY = "Try again, or add the expense by hand."
    const val TRY_AGAIN = "Try again"

    const val AMOUNT = "Amount"
    const val AMOUNT_ERROR = "Enter the amount paid, like 23.45"
    const val CURRENCY = "Currency"
    const val DATE = "Date"
    const val DATE_HINT = "YYYY-MM-DD"
    const val DATE_ERROR = "Enter a date like 2026-12-08"
    const val TIME = "Time (optional)"
    const val TIME_HINT = "HH:MM"
    const val TIME_ERROR = "Enter a time like 15:32, or leave it empty"
    const val SHOP = "Shop"
    const val SHOP_ERROR = "Enter the shop name"
    const val RETURN_BY = "Return by (optional)"
    const val WARRANTY = "Warranty until (optional)"
    const val OPTIONAL_DATE_ERROR = "Enter a date like 2027-01-14, or leave it empty"

    const val PAYMENT_FOUND = "Matches a Google Pay payment"
    const val LINK = "Attach to this payment"
    const val NO_PAYMENT = "No Google Pay payment of this amount within 10 minutes. It will be saved as a new expense."
    const val NO_TIME = "Add the time to look for a matching Google Pay payment."

    const val SAVE = "Save"
    const val SCAN_AGAIN = "Scan again"
    const val RESCAN_FAILED = "The new scan could not be read. The receipt below is kept."
    const val SAVE_FAILED = "Could not save. Nothing was changed; try again."
}
