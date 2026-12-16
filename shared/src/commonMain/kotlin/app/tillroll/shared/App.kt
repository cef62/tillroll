package app.tillroll.shared

import androidx.compose.runtime.Composable
import app.tillroll.shared.ui.TillrollApp
import app.tillroll.shared.ui.navigation.rememberNavigator
import app.tillroll.shared.ui.theme.TillrollTheme

/** Root of the UI, shared by every platform. [scan] is the scan flow (see [TillrollApp]). */
@Composable
fun App(scan: (@Composable (onClose: () -> Unit) -> Unit)? = null) {
    TillrollTheme {
        val navigator = rememberNavigator()
        if (scan != null) TillrollApp(navigator, scan) else TillrollApp(navigator)
    }
}
