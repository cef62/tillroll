package app.tillroll.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import app.tillroll.security.AUTO_LOCK_MS
import app.tillroll.security.BiometricResult
import app.tillroll.security.Biometrics
import app.tillroll.security.LockController
import app.tillroll.security.LockStore
import app.tillroll.security.PasswordHash
import app.tillroll.security.PasswordRecord
import app.tillroll.shared.App
import app.tillroll.shared.ui.lock.AppLock
import app.tillroll.shared.ui.lock.Biometric
import app.tillroll.shared.ui.lock.FixedAppLock
import app.tillroll.shared.ui.lock.LockMessage
import app.tillroll.shared.ui.lock.LockState
import app.tillroll.shared.ui.screens.AppLockScreen
import app.tillroll.shared.ui.screens.LockScreen
import app.tillroll.shared.ui.theme.TillrollTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class MemoryStore : LockStore {
    override var password: PasswordRecord? = null
    override var failures = 0
    override var retryAt = 0L
    override var biometricBlob: ByteArray? = null
}

private object NoBiometrics : Biometrics {
    override val available = false

    override fun enroll(onResult: (BiometricResult) -> Unit) = Unit

    override fun authenticate(
        blob: ByteArray,
        onResult: (BiometricResult) -> Unit,
    ) = Unit

    override fun forget() = Unit
}

/** Holds every password check until [release] completes, so the checking state can be seen. */
private class SlowLock(
    state: LockState,
) : AppLock by FixedAppLock(state) {
    val release = CompletableDeferred<Unit>()

    override suspend fun unlock(password: String) = release.await()
}

/** The app lock through the real UI and the real lock logic (ADR 0110), plus screenshots of its states. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class AppLockTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val store = MemoryStore()
    private var clock = 1_000_000L

    private fun controller() = LockController(store, NoBiometrics, { clock }, PasswordHash(iterations = 1_000))

    private fun passwordField() = compose.onNode(hasSetTextAction())

    @Test
    fun setThePasswordThenAutoLockHidesTheAppUntilItIsTyped() {
        val lock = controller()
        compose.setContent { App(lock) }

        // Settings → App lock → Set a password.
        compose.onNode(hasText("Settings") and isSelectable()).performClick()
        compose.onNodeWithText("App lock").performClick()
        compose.onNodeWithText("Set a password").performClick()
        compose.onNodeWithText("New password").performTextInput("correct horse")
        compose.onNodeWithText("Repeat new password").performTextInput("correct horse")
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { lock.state.value.enabled }
        compose.onNodeWithText("Change password").assertExists()

        // 30 s in the background: the lock screen replaces the app, and Back does not reach it.
        compose.runOnIdle {
            lock.onBackground()
            clock += AUTO_LOCK_MS
            lock.onForeground()
        }
        compose.onNodeWithText("Tillroll is locked").assertExists()
        compose.onNodeWithText("Change password").assertDoesNotExist()

        // An empty field does nothing.
        compose.onNodeWithText("Unlock").performClick()
        compose.runOnIdle { assertNull(lock.state.value.message) }
        passwordField().performTextInput("wrong horse")
        compose.onNodeWithText("Unlock").performClick()
        compose.waitUntil(5_000) { lock.state.value.message == LockMessage.WrongPassword }
        compose.onNodeWithText("Wrong password").assertExists()
        compose.onNodeWithText("Change password").assertDoesNotExist()

        passwordField().performTextInput("correct horse")
        compose.onNodeWithText("Unlock").performClick()
        compose.waitUntil(5_000) { !lock.state.value.locked }
        // Back on the screen the user left.
        compose.onNodeWithText("Change password").assertExists()
    }

    @Test
    fun aRingTurnsAroundTheLockWhileThePasswordIsChecked() {
        // The check takes about a second on a phone (PBKDF2): the owner saw nothing move and asked for feedback.
        val lock = SlowLock(LockState(enabled = true, locked = true))
        compose.setContent { TillrollTheme { LockScreen(lock) } }
        compose.onNodeWithContentDescription("Checking password").assertDoesNotExist()
        passwordField().performTextInput("correct horse")
        compose.onNodeWithText("Unlock").performClick()
        compose.onNodeWithContentDescription("Checking password").assertExists()
        compose.onRoot().captureRoboImage(screenshot("lock_screen_checking_light"))
        compose.assertAccessible()
        compose.runOnIdle { lock.release.complete(Unit) }
        compose.onNodeWithContentDescription("Checking password").assertDoesNotExist()
    }

    @Test
    fun backOnTheLockScreenLeavesTheAppInsteadOfShowingIt() {
        compose.setContent { App(FixedAppLock(LockState(enabled = true, locked = true))) }
        Espresso.pressBackUnconditionally()
        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun lockScreenLight() = lockScreen(dark = false)

    @Test
    fun lockScreenDark() = lockScreen(dark = true)

    // Fingerprint on, after a new enrolment invalidated its key: the longest message the screen shows.
    private fun lockScreen(dark: Boolean) {
        val state =
            LockState(
                enabled = true,
                locked = true,
                biometric = Biometric.On,
                message = LockMessage.BiometricInvalidated,
            )
        compose.setContent { TillrollTheme(darkTheme = dark) { LockScreen(FixedAppLock(state)) } }
        compose.onRoot().captureRoboImage(screenshot("lock_screen_${if (dark) "dark" else "light"}"))
        compose.assertAccessible()
    }

    @Test
    fun appLockSettingsWhenOn() {
        val state = LockState(enabled = true, biometric = Biometric.On)
        compose.setContent { TillrollTheme { AppLockScreen(FixedAppLock(state)) {} } }
        compose.onRoot().captureRoboImage(screenshot("app_lock_on_light"))
        compose.assertAccessible()
    }
}
