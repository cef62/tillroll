package app.tillroll.android.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.checkRoboAccessibility
import org.junit.Assert.assertTrue
import org.junit.Assert.fail

/**
 * Fails when anything on screen breaks the 2.0b accessibility gate: Google's Accessibility Test Framework (touch
 * targets, labels, contrast, at warning level) plus our own check that every clickable node has a TalkBack label
 * and a touch area of at least 48 x 48 dp. The own check also proves the screen had clickables to check, so the
 * gate cannot pass by checking nothing.
 */
fun ComposeContentTestRule.assertAccessible(minClickables: Int = 1) {
    assertAtfPasses()
    assertClickablesLabelledAndLargeEnough(minClickables)
}

@OptIn(ExperimentalRoborazziApi::class)
fun ComposeContentTestRule.assertAtfPasses() {
    onRoot().checkRoboAccessibility(
        roborazziATFAccessibilityCheckOptions =
            RoborazziATFAccessibilityCheckOptions(
                checker = RoborazziATFAccessibilityChecker(),
                failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
            ),
    )
}

fun ComposeContentTestRule.assertClickablesLabelledAndLargeEnough(minClickables: Int) {
    val clickables = onAllNodes(hasClickAction()).fetchSemanticsNodes()
    assertTrue(
        "expected at least $minClickables clickable nodes, found ${clickables.size}",
        clickables.size >= minClickables,
    )
    val minPx = with(density) { 48.dp.toPx() }
    val problems =
        clickables.mapNotNull { node ->
            val label =
                (
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                        node.config
                            .getOrNull(SemanticsProperties.Text)
                            .orEmpty()
                            .map { it.text }
                ).filter { it.isNotBlank() }
            // Touch bounds: Compose widens a small pointer target to 48 dp, and TalkBack's focus box uses the same
            // widened bounds. A node with only a semantic click action gets no widening and fails here.
            val bounds = node.touchBoundsInRoot
            when {
                label.isEmpty() -> "node ${node.id} has no TalkBack label"
                bounds.width < minPx - 0.5f || bounds.height < minPx - 0.5f ->
                    "\"${label.joinToString()}\" touch area is ${bounds.width / density.density} x " +
                        "${bounds.height / density.density} dp, under 48 x 48"
                else -> null
            }
        }
    if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
}
