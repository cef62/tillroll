package app.tillroll.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import app.tillroll.shared.ui.components.AmountText
import app.tillroll.shared.ui.components.EmptyState
import app.tillroll.shared.ui.components.ExpenseRow
import app.tillroll.shared.ui.components.NavigationRow
import app.tillroll.shared.ui.components.SectionHeader
import app.tillroll.shared.ui.components.TillrollIcons
import app.tillroll.shared.ui.screens.SettingsScreen
import app.tillroll.shared.ui.theme.TillrollTheme
import app.tillroll.shared.update.UpdateState
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The shared components with invented sample data, light and dark. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class ComponentsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun light() = gallery(dark = false)

    @Test
    fun dark() = gallery(dark = true)

    @Test
    fun emptyStateScrollsWhenItDoesNotFit() {
        val body = "The last line of an explanation too long for a short landscape window."
        compose.setContent {
            TillrollTheme {
                Box(
                    Modifier.size(width = 300.dp, height = 120.dp),
                ) { EmptyState(TillrollIcons.Overview, "Title", body) }
            }
        }
        compose.onNodeWithText(body).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsScrollsWhenItDoesNotFit() {
        compose.setContent {
            TillrollTheme {
                Box(
                    Modifier.size(width = 300.dp, height = 140.dp),
                ) {
                    SettingsScreen(
                        onGooglePayCapture = {},
                        appVersion = "0.2.0",
                        update = UpdateState.Idle,
                        rulesVersion = 1,
                        onCheckUpdate = {},
                        onInstallUpdate = {},
                    )
                }
            }
        }
        compose.onNodeWithText("Google Wallet", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Payment parsing rules").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun backArrowMirrorsInRightToLeftLayouts() {
        assertTrue(TillrollIcons.Back.autoMirror)
    }

    private fun gallery(dark: Boolean) {
        compose.setContent {
            TillrollTheme(darkTheme = dark) {
                Surface {
                    Column {
                        SectionHeader("Today")
                        ExpenseRow("Corner bakery", "Food · Google Pay", "€4.80", onClick = {})
                        HorizontalDivider()
                        ExpenseRow("Hardware store", "Home · Receipt", "$1,741.47", onClick = {})
                        SectionHeader("Settings row")
                        NavigationRow("Google Pay payments", "Notification access", TillrollIcons.Notifications, {})
                        SectionHeader("Amounts")
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            AmountText("€1,111.11")
                            AmountText("€8,888.88")
                            AmountText("$42.00", style = MaterialTheme.typography.displaySmall)
                        }
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage(screenshot(if (dark) "components_dark" else "components_light"))
        compose.assertAccessible(minClickables = 3)
    }
}
