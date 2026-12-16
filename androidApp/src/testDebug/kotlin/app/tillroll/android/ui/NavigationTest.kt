package app.tillroll.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import app.tillroll.shared.App
import app.tillroll.shared.ui.TillrollApp
import app.tillroll.shared.ui.navigation.Navigator
import app.tillroll.shared.ui.navigation.Route
import app.tillroll.shared.ui.navigation.rememberNavigator
import app.tillroll.shared.ui.theme.TillrollTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Smoke test of the navigation graph through the real UI: taps, the Back button and system Back. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class NavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** A navigation bar item; the top app bar repeats the same word as the screen title. */
    private fun tab(label: String) = compose.onNode(hasText(label) and isSelectable())

    @Test
    fun everyScreenIsReachable() {
        compose.setContent { App() }
        compose.onNodeWithText("No spending yet this month").assertExists()

        tab("Expenses").performClick()
        compose.onNodeWithText("No expenses yet").assertExists()
        tab("Expenses").assertIsSelected()

        compose.onNodeWithContentDescription("Add expense").performClick()
        compose.onNodeWithText("Add expense").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("No expenses yet").assertExists()

        compose.onNodeWithContentDescription("Scan receipt").performClick()
        compose.onNodeWithText("The camera opens here to scan a paper receipt.").assertExists()
        Espresso.pressBack()
        compose.onNodeWithText("No expenses yet").assertExists()

        tab("Budgets").performClick()
        compose.onNodeWithText("No budgets yet").assertExists()

        tab("Settings").performClick()
        compose.onNodeWithText("Google Pay payments").performClick()
        compose.onNodeWithText("Google Wallet notifications", substring = true).assertExists()

        // System Back walks the stack: notification access → Settings → Overview.
        Espresso.pressBack()
        compose.onNodeWithText("Google Pay payments").assertExists()
        Espresso.pressBack()
        compose.onNodeWithText("No spending yet this month").assertExists()
    }

    @Test
    fun expenseDetailOpensFromTheNavigator() {
        val navigator = Navigator(listOf(Route.Overview, Route.Expenses))
        compose.setContent { TillrollTheme { TillrollApp(navigator) } }
        compose.runOnIdle { navigator.open(Route.ExpenseDetail("e1")) }
        compose.onNodeWithText("Amount, shop, category", substring = true).assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.runOnIdle { assertEquals(Route.Expenses, navigator.current) }
    }

    @Test
    fun backAtOverviewLeavesTheApp() {
        compose.setContent { App() }
        Espresso.pressBackUnconditionally()
        assertTrue("Back at the root must finish the activity", compose.activity.isFinishing)
    }

    @Test
    fun backStackSurvivesRecreation() {
        val tester = StateRestorationTester(compose)
        tester.setContent { TillrollTheme { TillrollApp(rememberNavigator()) } }
        tab("Settings").performClick()
        compose.onNodeWithText("Google Pay payments").performClick()
        tester.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Google Wallet notifications", substring = true).assertExists()
        Espresso.pressBack()
        compose.onNodeWithText("Google Pay payments").assertExists()
    }
}
