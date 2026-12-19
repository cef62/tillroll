package app.tillroll.security

import app.tillroll.shared.ui.lock.AppLock
import app.tillroll.shared.ui.lock.Biometric
import app.tillroll.shared.ui.lock.LockMessage
import app.tillroll.shared.ui.lock.LockState
import app.tillroll.shared.ui.lock.MIN_PASSWORD_LENGTH
import app.tillroll.shared.ui.lock.PasswordChange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** Lock after this long in the background (screen off counts: the activity stops). */
const val AUTO_LOCK_MS = 30_000L

/** The longest stay in a trusted activity of ours (the document scanner) that does not lock. */
const val EXTERNAL_ACTIVITY_MS = 10 * 60_000L

/** What the lock persists. Android keeps it in SharedPreferences; tests keep it in memory. */
interface LockStore {
    var password: PasswordRecord?
    var failures: Int

    /** When the next try is allowed, on the [LockController.now] clock. */
    var retryAt: Long

    /** The token encrypted by the fingerprint-bound key; null when fingerprint unlock is off. */
    var biometricBlob: ByteArray?
}

/** The system fingerprint prompt over a Keystore key that a new enrolment invalidates. */
interface Biometrics {
    /** Android 11+, a strong sensor and at least one fingerprint enrolled. */
    val available: Boolean

    fun enroll(onResult: (BiometricResult) -> Unit)

    fun authenticate(
        blob: ByteArray,
        onResult: (BiometricResult) -> Unit,
    )

    fun forget()
}

sealed interface BiometricResult {
    class Enrolled(
        val blob: ByteArray,
    ) : BiometricResult

    data object Unlocked : BiometricResult

    /** The key is gone: a fingerprint was added or removed, or the screen lock was removed. */
    data object Invalidated : BiometricResult

    data object Cancelled : BiometricResult

    class Error(
        val text: String,
    ) : BiometricResult
}

/** Wrong-password back-off: free tries, then a wait that doubles, capped. */
object Throttle {
    const val FREE_TRIES = 5
    private const val FIRST_WAIT_MS = 30_000L
    private const val MAX_DOUBLINGS = 7 // 30 s * 2^7 = 64 min

    fun delay(failures: Int): Long =
        if (failures < FREE_TRIES) 0 else FIRST_WAIT_MS shl (failures - FREE_TRIES).coerceAtMost(MAX_DOUBLINGS)

    /**
     * Milliseconds left before the next try. The clock is `elapsedRealtime`, which restarts at boot: a stored
     * [retryAt] from before a reboot would then lie far ahead, so the wait is capped at the full delay (the caller
     * also rewrites such a [retryAt], so the cap does not hold forever).
     */
    fun remaining(
        failures: Int,
        retryAt: Long,
        now: Long,
    ): Long = (retryAt - now).coerceIn(0, delay(failures))
}

/**
 * The app lock (ADR 0110). The password guards the UI, not the data key: the database key stays usable without
 * the user (ADR 0040) so the Wallet listener can write while the app is locked. Biometric callbacks arrive on the
 * main thread; password checks run on [compute].
 */
class LockController(
    private val store: LockStore,
    private val biometrics: Biometrics,
    /** Monotonic milliseconds (`SystemClock.elapsedRealtime` on Android). */
    val now: () -> Long,
    private val hasher: PasswordHash = PasswordHash(),
    private val compute: CoroutineContext = Dispatchers.Default,
) : AppLock {
    private val mutex = Mutex()
    private var backgroundAt: Long? = null

    // A new process starts locked: process death or a reboot counts as leaving the app.
    private val mutableState = MutableStateFlow(LockState(locked = store.password != null).refreshed())
    override val state: StateFlow<LockState> = mutableState

    private var awayLimit = AUTO_LOCK_MS

    /**
     * Call right before opening an activity that returns a result to the app (the document scanner): the next stay
     * away may last up to [EXTERNAL_ACTIVITY_MS] instead of [AUTO_LOCK_MS], so a slow scan is not lost to the lock.
     * ponytail: if the activity never starts, the allowance waits for the next stay away; it is still bounded.
     */
    fun allowExternalActivity() {
        awayLimit = EXTERNAL_ACTIVITY_MS
    }

    fun onBackground() {
        backgroundAt = now()
    }

    fun onForeground() {
        val at = backgroundAt
        backgroundAt = null
        val limit = awayLimit
        if (at != null) awayLimit = AUTO_LOCK_MS
        mutableState.update {
            val lock = it.enabled && at != null && now() - at >= limit
            // Fingerprints may have been enrolled or removed while away.
            (if (lock) it.copy(locked = true, message = null) else it).refreshed()
        }
    }

    override suspend fun unlock(password: String) {
        mutex.withLock {
            if (!state.value.locked) return
            when (val result = check(password)) {
                Check.Ok -> mutableState.update { it.copy(locked = false, message = null) }
                Check.Wrong -> mutableState.update { it.copy(message = LockMessage.WrongPassword) }
                is Check.Wait -> mutableState.update { it.copy(message = LockMessage.Wait(result.seconds)) }
            }
        }
    }

    override fun unlockWithBiometric() {
        val blob = store.biometricBlob ?: return
        if (!state.value.locked) return
        biometrics.authenticate(blob) { result ->
            when (result) {
                BiometricResult.Unlocked -> {
                    resetFailures()
                    mutableState.update { it.copy(locked = false, message = null) }
                }

                BiometricResult.Invalidated -> {
                    forgetBiometric()
                    mutableState.update { it.copy(message = LockMessage.BiometricInvalidated).refreshed() }
                }

                is BiometricResult.Error -> {
                    mutableState.update { it.copy(message = LockMessage.BiometricError(result.text)) }
                }

                BiometricResult.Cancelled, is BiometricResult.Enrolled -> {
                    Unit
                }
            }
        }
    }

    override suspend fun setPassword(
        current: String?,
        new: String,
    ): PasswordChange =
        mutex.withLock {
            if (new.length < MIN_PASSWORD_LENGTH) return PasswordChange.TooShort
            if (store.password != null) {
                when (val result = check(current.orEmpty())) {
                    Check.Ok -> Unit
                    Check.Wrong -> return PasswordChange.WrongPassword
                    is Check.Wait -> return PasswordChange.Wait(result.seconds)
                }
            }
            store.password = withContext(compute) { hasher.hash(new) }
            mutableState.update { it.copy(message = null).refreshed() }
            PasswordChange.Done
        }

    override suspend fun turnOff(current: String): PasswordChange =
        mutex.withLock {
            when (val result = check(current)) {
                Check.Ok -> Unit
                Check.Wrong -> return PasswordChange.WrongPassword
                is Check.Wait -> return PasswordChange.Wait(result.seconds)
            }
            forgetBiometric()
            store.password = null
            mutableState.value = LockState().refreshed()
            PasswordChange.Done
        }

    override fun setBiometric(on: Boolean) {
        if (!on) {
            forgetBiometric()
            mutableState.update { it.copy(message = null).refreshed() }
            return
        }
        if (state.value.biometric != Biometric.Off) return
        biometrics.enroll { result ->
            when (result) {
                is BiometricResult.Enrolled -> {
                    store.biometricBlob = result.blob
                    mutableState.update { it.copy(message = null).refreshed() }
                }

                is BiometricResult.Error -> {
                    mutableState.update { it.copy(message = LockMessage.BiometricError(result.text)) }
                }

                else -> {
                    Unit
                }
            }
        }
    }

    private sealed interface Check {
        data object Ok : Check

        data object Wrong : Check

        data class Wait(
            val seconds: Int,
        ) : Check
    }

    // Callers hold [mutex], so two quick tries cannot both read the same failure count.
    private suspend fun check(password: String): Check {
        val record = store.password ?: return Check.Ok
        // After a reboot the stored retryAt belongs to the old boot's clock and may lie days ahead: restart the wait
        // from now, or the right password would be refused until the new uptime caught up (review round 1, M1).
        if (store.retryAt - now() >
            Throttle.delay(store.failures)
        ) {
            store.retryAt = now() + Throttle.delay(store.failures)
        }
        Throttle.remaining(store.failures, store.retryAt, now()).let { if (it > 0) return Check.Wait(it.toSeconds()) }
        if (withContext(compute) { hasher.verify(password, record) }) {
            resetFailures()
            return Check.Ok
        }
        val failures = store.failures + 1
        val delay = Throttle.delay(failures)
        store.failures = failures
        store.retryAt = now() + delay
        return if (delay > 0) Check.Wait(delay.toSeconds()) else Check.Wrong
    }

    private fun resetFailures() {
        store.failures = 0
        store.retryAt = 0
    }

    private fun forgetBiometric() {
        store.biometricBlob = null
        biometrics.forget()
    }

    private fun LockState.refreshed(): LockState {
        val enabled = store.password != null
        val biometric =
            when {
                !enabled || !biometrics.available -> Biometric.Unavailable
                store.biometricBlob != null -> Biometric.On
                else -> Biometric.Off
            }
        return copy(enabled = enabled, locked = locked && enabled, biometric = biometric)
    }

    private fun Long.toSeconds(): Int = ((this + 999) / 1000).toInt()
}
