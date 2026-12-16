package app.tillroll.shared.ui.navigation

import androidx.compose.runtime.saveable.SaverScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavigatorTest {
    @Test
    fun startsAtOverview() {
        val nav = Navigator()
        assertEquals(listOf<Route>(Route.Overview), nav.backStack)
        assertEquals(Tab.Overview, nav.currentTab)
    }

    @Test
    fun backFromAnotherTabReturnsToOverviewThenLeaves() {
        val nav = Navigator()
        nav.select(Tab.Budgets)
        assertTrue(nav.back())
        assertEquals(Route.Overview, nav.current)
        assertFalse(nav.back(), "Back at the root must leave the app")
        assertEquals(listOf<Route>(Route.Overview), nav.backStack)
    }

    @Test
    fun selectingATabDropsTheOldTabsHistory() {
        val nav = Navigator()
        nav.select(Tab.Expenses)
        nav.open(Route.EditExpense())
        nav.select(Tab.Settings)
        assertEquals(listOf(Route.Overview, Route.Settings), nav.backStack)
        nav.select(Tab.Overview)
        assertEquals(listOf<Route>(Route.Overview), nav.backStack)
    }

    @Test
    fun reselectingTheCurrentTabReturnsToItsTop() {
        val nav = Navigator()
        nav.select(Tab.Expenses)
        nav.open(Route.Scan)
        nav.select(Tab.Expenses)
        assertEquals(listOf(Route.Overview, Route.Expenses), nav.backStack)
    }

    @Test
    fun pushedScreenKeepsItsTabSelected() {
        val nav = Navigator()
        nav.select(Tab.Expenses)
        nav.open(Route.ExpenseDetail("e1"))
        assertEquals(Tab.Expenses, nav.currentTab)
        assertNull(Tab.of(nav.current))
    }

    @Test
    fun aSecondBackTapFromTheSameScreenDoesNothing() {
        val nav = Navigator()
        nav.select(Tab.Settings)
        nav.open(Route.NotificationAccess)
        assertTrue(nav.backFrom(Route.NotificationAccess))
        assertFalse(nav.backFrom(Route.NotificationAccess), "the screen is gone; Settings must stay")
        assertEquals(listOf(Route.Overview, Route.Settings), nav.backStack)
    }

    @Test
    fun tabsCannotBePushed() {
        assertFailsWith<IllegalArgumentException> { Navigator().open(Route.Expenses) }
    }

    @Test
    fun stackMustStartAtOverview() {
        assertFailsWith<IllegalArgumentException> { Navigator(listOf(Route.Expenses)) }
    }

    @Test
    fun backStackSurvivesSaveAndRestore() {
        val nav = Navigator()
        nav.select(Tab.Expenses)
        nav.open(Route.ExpenseDetail("e1"))
        nav.open(Route.EditExpense("e1"))
        val saved = with(Navigator.Saver) { SaverScope { true }.save(nav) }!!
        assertEquals(
            nav.backStack.toList(),
            Navigator.Saver
                .restore(saved)!!
                .backStack
                .toList(),
        )
    }

    @Test
    fun unreadableSavedStackRestoresToNothing() {
        // rememberSaveable then builds a fresh Navigator instead of crashing.
        assertNull(Navigator.Saver.restore("""[{"type":"RemovedRoute"}]"""))
        assertNull(Navigator.Saver.restore("[]"))
    }
}
