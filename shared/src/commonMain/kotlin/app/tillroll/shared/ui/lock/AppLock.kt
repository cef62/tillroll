package app.tillroll.shared.ui.lock

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The app lock as the UI sees it (ADR 0110): a password, optional fingerprint unlock and auto-lock. `:security`
 * implements it on Android; the UI only reads [state] and calls the actions, so screens can be tested with a fake.
 */
interface AppLock {
    val state: StateFlow<LockState>

    /** Checks [password] and unlocks on a match; a wrong one sets [LockMessage.WrongPassword] or [LockMessage.Wait]. */
    suspend fun unlock(password: String)

    /** Shows the system fingerprint prompt; the result arrives through [state]. */
    fun unlockWithBiometric()

    /** Sets the first password ([current] null) or changes it. Turns the lock on. */
    suspend fun setPassword(
        current: String?,
        new: String,
    ): PasswordChange

    /** Removes the password and fingerprint unlock after checking [current]. */
    suspend fun turnOff(current: String): PasswordChange

    /** Turning on shows the fingerprint prompt once to create the unlock key. */
    fun setBiometric(on: Boolean)
}

data class LockState(
    /** A password is set, so the app locks. */
    val enabled: Boolean = false,
    val locked: Boolean = false,
    val biometric: Biometric = Biometric.Unavailable,
    val message: LockMessage? = null,
)

enum class Biometric {
    /** No password set, no strong fingerprint sensor or none enrolled, or Android older than 11. */
    Unavailable,
    Off,
    On,
}

sealed interface LockMessage {
    data object WrongPassword : LockMessage

    /** Too many wrong passwords: the next try is accepted after [seconds]. */
    data class Wait(
        val seconds: Int,
    ) : LockMessage

    /** A fingerprint was added or removed, so the unlock key is gone; unlock with the password, then turn it on again. */
    data object BiometricInvalidated : LockMessage

    /** The system prompt failed (sensor error, lockout); [text] comes from Android. */
    data class BiometricError(
        val text: String,
    ) : LockMessage
}

sealed interface PasswordChange {
    data object Done : PasswordChange

    data object WrongPassword : PasswordChange

    data object TooShort : PasswordChange

    data class Wait(
        val seconds: Int,
    ) : PasswordChange
}

/** Fixed state with no-op actions: the default when no lock is wired in, and for screenshot tests. */
class FixedAppLock(
    initial: LockState = LockState(),
) : AppLock {
    override val state: StateFlow<LockState> = MutableStateFlow(initial)

    override suspend fun unlock(password: String) = Unit

    override fun unlockWithBiometric() = Unit

    override suspend fun setPassword(
        current: String?,
        new: String,
    ): PasswordChange = PasswordChange.Done

    override suspend fun turnOff(current: String): PasswordChange = PasswordChange.Done

    override fun setBiometric(on: Boolean) = Unit
}

/** Shortest password accepted. A phone already has a screen lock; this guards the app when the phone is unlocked. */
const val MIN_PASSWORD_LENGTH = 6
