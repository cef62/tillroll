package app.tillroll.shared.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle

/**
 * The app theme: fixed brand colours (no dynamic colour, so screenshots and contrast checks hold on every phone),
 * the default Material 3 type scale on the platform font, and default shapes. Follows the system dark setting.
 */
@Composable
fun TillrollTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}

/** Tabular figures so amounts line up in columns and do not shift width as digits change. */
fun TextStyle.tabularNumbers(): TextStyle = copy(fontFeatureSettings = "tnum")
