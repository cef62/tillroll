package app.tillroll.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.tillroll.shared.ui.AppSlots
import app.tillroll.shared.ui.LocalRetainedStore
import app.tillroll.shared.ui.RetainedStore
import app.tillroll.shared.ui.TillrollApp
import app.tillroll.shared.ui.lock.AppLock
import app.tillroll.shared.ui.lock.FixedAppLock
import app.tillroll.shared.ui.navigation.rememberNavigator
import app.tillroll.shared.ui.rememberRetained
import app.tillroll.shared.ui.screens.CaptureUi
import app.tillroll.shared.ui.screens.LockScreen
import app.tillroll.shared.ui.theme.TillrollTheme
import app.tillroll.shared.update.AppUpdates

/**
 * Root of the UI, shared by every platform. While [appLock] is locked only the lock screen is composed: nothing of
 * the app stays reachable by touch, TalkBack or Back. The back stack is kept, so unlocking returns to the same screen.
 * Screens keep unsaved work across the lock with [rememberRetained] (ADR 0161). [capture] comes from the platform
 * (Android: the Wallet listener, ADR 0080). [slots] are the feature screens wired to the store (see [AppSlots]).
 */
@Composable
fun App(
    appLock: AppLock = FixedAppLock(),
    capture: CaptureUi = CaptureUi(),
    updates: AppUpdates = AppUpdates.Fixed(appVersion = "0.0.1"),
    slots: AppSlots = AppSlots(),
) {
    TillrollTheme {
        val navigator = rememberNavigator()
        val state by appLock.state.collectAsState()
        // Updated while composing, before the screens leave because the lock engaged (ADR 0161).
        val retained = remember { RetainedStore() }.apply { update(state.locked) }
        CompositionLocalProvider(LocalRetainedStore provides retained) {
            when {
                state.locked -> LockScreen(appLock)
                else -> TillrollApp(navigator, appLock, capture, updates, slots)
            }
        }
    }
}
