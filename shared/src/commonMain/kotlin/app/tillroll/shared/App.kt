package app.tillroll.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.tillroll.shared.ui.TillrollApp
import app.tillroll.shared.ui.lock.AppLock
import app.tillroll.shared.ui.lock.FixedAppLock
import app.tillroll.shared.ui.navigation.rememberNavigator
import app.tillroll.shared.ui.screens.CaptureUi
import app.tillroll.shared.ui.screens.LockScreen
import app.tillroll.shared.ui.theme.TillrollTheme
import app.tillroll.shared.update.AppUpdates

/**
 * Root of the UI, shared by every platform. While [appLock] is locked only the lock screen is composed: nothing of
 * the app stays reachable by touch, TalkBack or Back. The back stack is kept, so unlocking returns to the same screen.
 * ponytail: unsaved text in a form (remember, not rememberSaveable) is lost when the app locks; keep form drafts in
 * saveable state if that bites. [capture] comes from the platform (Android: the Wallet listener, ADR 0080). [scan]
 * is the scan flow (see [TillrollApp]).
 */
@Composable
fun App(
    appLock: AppLock = FixedAppLock(),
    capture: CaptureUi = CaptureUi(),
    updates: AppUpdates = AppUpdates.Fixed(appVersion = "0.0.1"),
    scan: (@Composable (onClose: () -> Unit) -> Unit)? = null,
) {
    TillrollTheme {
        val navigator = rememberNavigator()
        val state by appLock.state.collectAsState()
        when {
            state.locked -> LockScreen(appLock)
            scan != null -> TillrollApp(navigator, appLock, capture, updates, scan)
            else -> TillrollApp(navigator, appLock, capture, updates)
        }
    }
}
