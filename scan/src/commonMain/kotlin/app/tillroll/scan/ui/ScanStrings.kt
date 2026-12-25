package app.tillroll.scan.ui

// English only, like :shared's Strings; moves to Compose resources with them.
internal object ScanStrings {
    const val TITLE = "Scan receipt"
    const val CONFIRM_TITLE = "Confirm receipt"
    const val READING = "Reading the receipt…"
    const val FAILED_TITLE = "The receipt could not be read"
    const val FAILED_BODY = "Try again, or add the expense by hand."
    const val TRY_AGAIN = "Try again"

    const val PAYMENT_FOUND = "Matches a Google Pay payment"
    const val LINK = "Attach to this payment"
    const val NO_PAYMENT = "No Google Pay payment of this amount within 10 minutes. It will be saved as a new expense."
    const val NO_TIME = "Add the time to look for a matching Google Pay payment."

    const val SAVE = "Save"
    const val SCAN_AGAIN = "Scan again"
    const val RESCAN_FAILED = "The new scan could not be read. The receipt below is kept."
    const val SAVE_FAILED = "Could not save. Nothing was changed; try again."
}
