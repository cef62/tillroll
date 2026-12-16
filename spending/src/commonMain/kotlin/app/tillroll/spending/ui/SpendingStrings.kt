package app.tillroll.spending.ui

import app.tillroll.shared.domain.Currency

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
}
