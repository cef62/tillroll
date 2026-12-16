package app.tillroll.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import app.tillroll.shared.ui.theme.TillrollTheme
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Proves each accessibility check fails on a broken screen, so a green gate means the checks really ran. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class AccessibilityCheckTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun atfRejectsAnUnlabelledTarget() {
        compose.setContent { TillrollTheme { Box(Modifier.size(20.dp).background(Color.Gray).clickable {}) } }
        assertThrows(Throwable::class.java) { compose.assertAtfPasses() }
    }

    @Test
    fun atfRejectsLowContrastText() {
        compose.setContent {
            TillrollTheme {
                Text(
                    "Faint",
                    Modifier.background(Color.White),
                    color = Color(0xFFDDDDDD),
                )
            }
        }
        assertThrows(Throwable::class.java) { compose.assertAtfPasses() }
    }

    @Test
    fun ownCheckRejectsAnUnlabelledTarget() {
        compose.setContent { TillrollTheme { Box(Modifier.size(48.dp).clickable {}) } }
        assertThrows(AssertionError::class.java) { compose.assertClickablesLabelledAndLargeEnough(1) }
    }

    @Test
    fun ownCheckRejectsASmallTarget() {
        // Compose widens any target with a click action to 48 dp, but only within its parent: a 20 dp parent clips
        // the widened area back to 20 dp.
        compose.setContent {
            TillrollTheme {
                Box(Modifier.size(20.dp)) {
                    Box(Modifier.fillMaxSize().semantics { contentDescription = "Tiny" }.clickable {})
                }
            }
        }
        assertThrows(AssertionError::class.java) { compose.assertClickablesLabelledAndLargeEnough(1) }
    }

    @Test
    fun ownCheckRejectsAScreenWithNothingToCheck() {
        compose.setContent { TillrollTheme { Text("No buttons") } }
        assertThrows(AssertionError::class.java) { compose.assertClickablesLabelledAndLargeEnough(1) }
    }
}
