package app.tillroll.shared.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * One back stack for the whole app, read by Navigation 3's NavDisplay. Overview is always the root, so Back from
 * any other tab returns to Overview before leaving the app (Material navigation-bar guidance).
 */
class Navigator(
    initial: List<Route> = listOf(Route.Overview),
) {
    init {
        require(initial.firstOrNull() == Route.Overview) { "the back stack must start at Overview: $initial" }
    }

    val backStack: SnapshotStateList<Route> = mutableStateListOf<Route>().apply { addAll(initial) }

    val current: Route get() = backStack.last()

    /** The tab that owns the current screen: the last top-level route on the stack. */
    val currentTab: Tab get() = backStack.asReversed().firstNotNullOf(Tab::of)

    /** Pushes a screen. Tabs go through [select], so the stack never holds two tabs. */
    fun open(route: Route) {
        require(Tab.of(route) == null) { "use select() for tab $route" }
        backStack.add(route)
    }

    /** Shows [tab] with its own history cleared; selecting the current tab again also returns to its top. */
    fun select(tab: Tab) {
        backStack.subList(1, backStack.size).clear()
        if (tab != Tab.Overview) backStack.add(tab.route)
    }

    /** Pops one screen. Returns false at the root, where Back should leave the app. */
    fun back(): Boolean {
        if (backStack.size <= 1) return false
        backStack.removeAt(backStack.lastIndex)
        return true
    }

    /**
     * Pops [route] only if it is still on top. A screen's Back button stays tappable while its pop animation runs;
     * without this guard a double tap would pop the screen below as well.
     */
    fun backFrom(route: Route): Boolean = current == route && back()

    companion object {
        private val routes = ListSerializer(Route.serializer())

        val Saver: Saver<Navigator, String> =
            Saver(
                save = { Json.encodeToString(routes, it.backStack.toList()) },
                // A stack saved by another app version may not decode; start fresh rather than crash.
                restore = { runCatching { Navigator(Json.decodeFromString(routes, it)) }.getOrNull() },
            )
    }
}

@Composable
fun rememberNavigator(): Navigator = rememberSaveable(saver = Navigator.Saver) { Navigator() }
