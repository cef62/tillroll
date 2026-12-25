package app.tillroll.shared.ui.navigation

import kotlinx.serialization.Serializable

/**
 * Every destination in the app. Serializable so the back stack survives configuration changes and process death.
 * Expense ids are strings until step 2.0a fixes the id type; feature lanes replace them then.
 */
@Serializable
sealed interface Route {
    @Serializable
    data object Overview : Route

    @Serializable
    data object Expenses : Route

    @Serializable
    data object Budgets : Route

    @Serializable
    data object Settings : Route

    @Serializable
    data class ExpenseDetail(
        val expenseId: String,
    ) : Route

    /** Adds a new expense when [expenseId] is null, edits it otherwise. */
    @Serializable
    data class EditExpense(
        val expenseId: String? = null,
    ) : Route

    @Serializable
    data object Scan : Route

    @Serializable
    data object NotificationAccess : Route

    @Serializable
    data object AppLock : Route

    /** Backup folder, export and restore (ADR 0120, 0150). */
    @Serializable
    data object Backup : Route

    /** Trip export: CSV and receipts for a work trip (ADR 0170). */
    @Serializable
    data object TripExport : Route
}

/** The top-level destinations in the navigation bar, in display order. */
enum class Tab(
    val route: Route,
) {
    Overview(Route.Overview),
    Expenses(Route.Expenses),
    Budgets(Route.Budgets),
    Settings(Route.Settings),
    ;

    companion object {
        fun of(route: Route): Tab? = entries.firstOrNull { it.route == route }
    }
}
