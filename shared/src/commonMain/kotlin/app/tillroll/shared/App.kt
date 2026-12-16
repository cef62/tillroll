package app.tillroll.shared

import androidx.compose.runtime.Composable
import app.tillroll.shared.ui.TillrollApp
import app.tillroll.shared.ui.navigation.rememberNavigator
import app.tillroll.shared.ui.screens.CaptureUi
import app.tillroll.shared.ui.theme.TillrollTheme

/** Root of the UI, shared by every platform. [capture] comes from the platform (Android: the Wallet listener). */
@Composable
fun App(capture: CaptureUi = CaptureUi()) {
    TillrollTheme { TillrollApp(rememberNavigator(), capture) }
}
