package app.tillroll.spending.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Material Symbols (Outlined, weight 400, Apache 2.0) path data, as in shared `TillrollIcons` (ADR 0060). */
internal object SpendingIcons {
    val Previous: ImageVector by lazy {
        symbol("chevron_left", "M560-240 320-480l240-240 56 56-184 184 184 184-56 56Z")
    }
    val Next: ImageVector by lazy {
        symbol("chevron_right", "M504-480 320-664l56-56 240 240-240 240-56-56 184-184Z")
    }
}

// Symbols use a 960-unit viewport whose y axis runs from -960 to 0, hence the translation. Mirrored in
// right-to-left layouts, where "previous" points right.
private fun symbol(
    name: String,
    pathData: String,
): ImageVector =
    ImageVector
        .Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 960f,
            viewportHeight = 960f,
            autoMirror = true,
        ).addGroup(translationY = 960f)
        .addPath(pathData = addPathNodes(pathData), fill = SolidColor(Color.Black))
        .clearGroup()
        .build()
