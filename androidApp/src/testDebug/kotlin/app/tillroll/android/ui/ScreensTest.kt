package app.tillroll.android.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.tillroll.shared.ui.TillrollApp
import app.tillroll.shared.ui.navigation.Navigator
import app.tillroll.shared.ui.navigation.Route
import app.tillroll.shared.ui.theme.TillrollTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Every screen of the navigation graph, light and dark: a screenshot compared against androidApp/screenshots
 * (gate: `-Proborazzi.test.verify=true`) and the accessibility checks.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class ScreensTest(
    private val name: String,
    private val stack: List<Route>,
    private val dark: Boolean,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun screen() {
        compose.setContent { TillrollTheme(darkTheme = dark) { TillrollApp(Navigator(stack)) } }
        compose.onRoot().captureRoboImage(screenshot(name))
        compose.assertAccessible()
    }

    companion object {
        private val screens: List<Pair<String, List<Route>>> =
            listOf(
                "overview" to listOf(Route.Overview),
                "expenses" to listOf(Route.Overview, Route.Expenses),
                "budgets" to listOf(Route.Overview, Route.Budgets),
                "settings" to listOf(Route.Overview, Route.Settings),
                "expense_detail" to listOf(Route.Overview, Route.Expenses, Route.ExpenseDetail("e1")),
                "add_expense" to listOf(Route.Overview, Route.Expenses, Route.EditExpense()),
                "edit_expense" to
                    listOf(Route.Overview, Route.Expenses, Route.ExpenseDetail("e1"), Route.EditExpense("e1")),
                "scan" to listOf(Route.Overview, Route.Expenses, Route.Scan),
                "notification_access" to listOf(Route.Overview, Route.Settings, Route.NotificationAccess),
                "app_lock" to listOf(Route.Overview, Route.Settings, Route.AppLock),
                "backup" to listOf(Route.Overview, Route.Settings, Route.Backup),
                "trip_export" to listOf(Route.Overview, Route.Settings, Route.TripExport),
            )

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun parameters(): List<Array<Any>> =
            screens.flatMap { (name, stack) ->
                listOf(arrayOf<Any>("${name}_light", stack, false), arrayOf<Any>("${name}_dark", stack, true))
            }
    }
}

/** A mid-size phone at a density that keeps the committed images small. */
const val PHONE = "w411dp-h891dp-xhdpi"

fun screenshot(name: String) = "screenshots/$name.png"
