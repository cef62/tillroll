package app.tillroll.shared.ui

import app.tillroll.shared.update.UpdateState

// ponytail: English only, in one object so a move to Compose resources (when a second language comes) is mechanical.
internal object Strings {
    const val OVERVIEW = "Overview"
    const val EXPENSES = "Expenses"
    const val BUDGETS = "Budgets"
    const val SETTINGS = "Settings"
    const val BACK = "Back"

    const val OVERVIEW_EMPTY_TITLE = "No spending yet this month"
    const val OVERVIEW_EMPTY_BODY = "Google Pay payments and the receipts you scan show up here."

    const val EXPENSES_EMPTY_TITLE = "No expenses yet"
    const val EXPENSES_EMPTY_BODY = "Add one by hand, or scan a receipt."
    const val ADD_EXPENSE = "Add expense"
    const val SCAN_RECEIPT = "Scan receipt"

    const val BUDGETS_EMPTY_TITLE = "No budgets yet"
    const val BUDGETS_EMPTY_BODY = "Set a monthly limit for a category. Each currency keeps its own total."

    const val SETTINGS_CAPTURE = "Capture"
    const val GOOGLE_PAY_CAPTURE = "Google Pay payments"
    const val GOOGLE_PAY_CAPTURE_BODY = "Read payment notifications from Google Wallet"
    const val SETTINGS_UPDATES = "Updates"
    const val APP_UPDATES = "App updates"
    const val PARSING_RULES = "Payment parsing rules"

    fun updateStatus(
        appVersion: String,
        state: UpdateState,
    ): String =
        when (state) {
            UpdateState.Idle -> "Version $appVersion. Tap to check for updates"
            UpdateState.Checking -> "Checking for updates…"
            UpdateState.UpToDate -> "Version $appVersion is the latest"
            is UpdateState.Available -> "Version ${state.version} is ready. Tap to install"
            is UpdateState.Downloading -> "Downloading version ${state.version}…"
            UpdateState.Installing -> "Confirm the update in the system dialog"
            is UpdateState.Failed ->
                when (state.reason) {
                    UpdateState.Reason.Network -> "Could not reach the update server. Tap to retry"
                    UpdateState.Reason.Rejected -> "The update failed its security check and was deleted. Tap to retry"
                    UpdateState.Reason.NotInstalled -> "The update was not installed. Tap to retry"
                }
        }

    fun rulesStatus(version: Int) = "Version $version"

    const val EXPENSE = "Expense"
    const val EDIT_EXPENSE = "Edit expense"
    const val NOT_BUILT_TITLE = "Coming soon"
    const val EXPENSE_DETAIL_BODY = "Amount, shop, category and the attached receipt will show here."
    const val EDIT_EXPENSE_BODY = "A form for amount, currency, date, shop and category will show here."
    const val SCAN_BODY = "The camera opens here to scan a paper receipt."
    const val NOTIFICATION_ACCESS_BODY =
        "This screen will explain why Tillroll reads Google Wallet notifications and open the system setting."
}
