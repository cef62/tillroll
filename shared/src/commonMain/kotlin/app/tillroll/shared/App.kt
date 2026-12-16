package app.tillroll.shared

import androidx.compose.runtime.Composable
import app.tillroll.shared.ui.TillrollApp
import app.tillroll.shared.ui.navigation.rememberNavigator
import app.tillroll.shared.ui.theme.TillrollTheme
import app.tillroll.shared.update.AppUpdates

/** Root of the UI, shared by every platform. */
@Composable
fun App(updates: AppUpdates = AppUpdates.Fixed(appVersion = "0.0.1")) {
    TillrollTheme { TillrollApp(rememberNavigator(), updates) }
}
