package app.tillroll.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.tillroll.shared.ui.TillrollApp
import app.tillroll.shared.ui.navigation.Navigator
import app.tillroll.shared.ui.navigation.Route
import app.tillroll.shared.ui.theme.TillrollTheme
import app.tillroll.shared.update.AppUpdates
import app.tillroll.shared.update.UpdateState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Settings "App updates" row: checks when nothing was found, installs once an update is ready (ADR 0140). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class UpdatesRowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private class Recording : AppUpdates {
        override val appVersion = "0.2.0"
        override val state = MutableStateFlow<UpdateState>(UpdateState.Idle)
        override val rulesVersion = MutableStateFlow(3)
        val calls = mutableListOf<String>()

        override fun check() {
            calls += "check"
        }

        override fun install() {
            calls += "install"
        }
    }

    @Test
    fun tapChecksThenInstalls() {
        val updates = Recording()
        compose.setContent {
            TillrollTheme { TillrollApp(Navigator(listOf(Route.Overview, Route.Settings)), updates = updates) }
        }

        compose.onNodeWithText("Version 3").assertExists()
        compose.onNodeWithText("Version 0.2.0. Tap to check for updates").performClick()
        compose.runOnIdle { updates.state.value = UpdateState.Available("0.3.0") }
        compose.onNodeWithText("Version 0.3.0 is ready. Tap to install").performClick()
        compose.runOnIdle { updates.state.value = UpdateState.Failed(UpdateState.Reason.Rejected) }
        compose.onNodeWithText("failed its security check", substring = true).performClick()
        compose.runOnIdle { assertEquals(listOf("check", "install", "check"), updates.calls) }
    }
}
