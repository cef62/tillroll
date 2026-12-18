package app.tillroll.security

import app.tillroll.shared.ui.lock.Biometric
import app.tillroll.shared.ui.lock.LockMessage
import app.tillroll.shared.ui.lock.PasswordChange
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class MemoryStore : LockStore {
    override var password: PasswordRecord? = null
    override var failures = 0
    override var retryAt = 0L
    override var biometricBlob: ByteArray? = null
}

/** Stands in for the Keystore and the prompt: [next] is what the next prompt returns. */
private class FakeBiometrics : Biometrics {
    override var available = true
    var next: BiometricResult = BiometricResult.Unlocked
    var forgotten = 0

    override fun enroll(onResult: (BiometricResult) -> Unit) = onResult(BiometricResult.Enrolled(byteArrayOf(1, 2, 3)))

    override fun authenticate(
        blob: ByteArray,
        onResult: (BiometricResult) -> Unit,
    ) = onResult(next)

    override fun forget() {
        forgotten++
    }
}

class LockControllerTest {
    private val store = MemoryStore()
    private val biometrics = FakeBiometrics()
    private var clock = 1_000_000L

    // Few iterations: the hashing is tested in PasswordHashTest; here only the lock logic.
    private fun controller() = LockController(store, biometrics, { clock }, PasswordHash(iterations = 1_000))

    private fun lockedWith(password: String): LockController =
        runBlocking {
            controller().apply { assertEquals(PasswordChange.Done, setPassword(null, password)) }
        }.let { controller() }

    @Test
    fun noPasswordMeansNoLock() {
        val lock = controller()
        assertFalse(lock.state.value.enabled)
        assertFalse(lock.state.value.locked)
        lock.onBackground()
        clock += 10 * AUTO_LOCK_MS
        lock.onForeground()
        assertFalse(lock.state.value.locked)
    }

    @Test
    fun aNewProcessStartsLocked() {
        val lock = lockedWith("correct horse")
        assertTrue(lock.state.value.enabled)
        assertTrue(lock.state.value.locked)
    }

    @Test
    fun aWrongPasswordStaysLockedAndSaysSo(): Unit =
        runBlocking {
            val lock = lockedWith("correct horse")
            lock.unlock("correct hors")
            assertTrue(lock.state.value.locked)
            assertEquals(LockMessage.WrongPassword, lock.state.value.message)
            lock.unlock("")
            assertTrue(lock.state.value.locked)
            lock.unlock("correct horse")
            assertFalse(lock.state.value.locked)
            assertNull(lock.state.value.message)
        }

    @Test
    fun tooManyWrongPasswordsForceAWaitThatSurvivesARestart(): Unit =
        runBlocking {
            var lock = lockedWith("correct horse")
            repeat(Throttle.FREE_TRIES - 1) { lock.unlock("wrong") }
            assertEquals(LockMessage.WrongPassword, lock.state.value.message)
            lock.unlock("wrong")
            assertEquals(LockMessage.Wait(30), lock.state.value.message)
            // The right password is refused during the wait, also after the app is killed and restarted.
            lock = controller()
            lock.unlock("correct horse")
            assertTrue(lock.state.value.locked)
            assertEquals(LockMessage.Wait(30), lock.state.value.message)
            clock += 30_000
            lock.unlock("wrong")
            assertEquals(LockMessage.Wait(60), lock.state.value.message, "the wait doubles")
            clock += 60_000
            lock.unlock("correct horse")
            assertFalse(lock.state.value.locked)
            assertEquals(0, store.failures)
        }

    @Test
    fun aRebootCannotStretchTheWait() {
        // elapsedRealtime restarts at boot: a retryAt from the old boot must not mean hours of waiting.
        assertEquals(30_000, Throttle.remaining(failures = 5, retryAt = 9_000_000_000, now = 5_000))
        assertEquals(0, Throttle.remaining(failures = 5, retryAt = 1_000, now = 5_000))
        assertEquals(30_000L shl 7, Throttle.delay(100), "capped")
    }

    @Test
    fun afterARebootTheWaitEndsAndTheRightPasswordWorks(): Unit =
        runBlocking {
            // Review round 1, M1: the old boot's retryAt kept every try refused until the new uptime caught up.
            clock = 10L * 24 * 3600 * 1000
            var lock = lockedWith("correct horse")
            repeat(Throttle.FREE_TRIES) { lock.unlock("wrong") }
            assertEquals(LockMessage.Wait(30), lock.state.value.message)

            clock = 60_000 // reboot: elapsedRealtime restarts
            lock = controller()
            lock.unlock("correct horse")
            assertEquals(LockMessage.Wait(30), lock.state.value.message, "the wait restarts at boot, no longer")
            clock += 30_000
            lock.unlock("correct horse")
            assertFalse(lock.state.value.locked)
        }

    @Test
    fun locksThirtySecondsAfterLeavingTheAppAndNotBefore(): Unit =
        runBlocking {
            val lock = lockedWith("correct horse")
            lock.unlock("correct horse")

            lock.onBackground()
            clock += AUTO_LOCK_MS - 1
            lock.onForeground()
            assertFalse(lock.state.value.locked, "29.999 s away keeps it open")

            lock.onBackground()
            clock += AUTO_LOCK_MS
            lock.onForeground()
            assertTrue(lock.state.value.locked, "30 s away locks")

            // Time in the foreground never counts: only a stop starts the timer.
            lock.unlock("correct horse")
            clock += 10 * AUTO_LOCK_MS
            lock.onForeground()
            assertFalse(lock.state.value.locked)
        }

    @Test
    fun aScanMayTakeTenMinutesButOnlyOnce(): Unit =
        runBlocking {
            // 2B: the ML Kit scanner is another activity; a slow scan must not come back locked and lose the scan.
            val lock = lockedWith("correct horse")
            lock.unlock("correct horse")

            lock.allowExternalActivity()
            lock.onBackground()
            clock += EXTERNAL_ACTIVITY_MS - 1
            lock.onForeground()
            assertFalse(lock.state.value.locked, "a scan under 10 min keeps it open")

            // The allowance is used up: the next ordinary stay away locks after 30 s again.
            lock.onBackground()
            clock += AUTO_LOCK_MS
            lock.onForeground()
            assertTrue(lock.state.value.locked)

            lock.unlock("correct horse")
            lock.allowExternalActivity()
            lock.onBackground()
            clock += EXTERNAL_ACTIVITY_MS
            lock.onForeground()
            assertTrue(lock.state.value.locked, "10 min or more in the scanner still locks")
        }

    @Test
    fun aNewFingerprintInvalidatesTheKeyAndFallsBackToThePassword(): Unit =
        runBlocking {
            val lock = lockedWith("correct horse")
            lock.unlock("correct horse")
            lock.setBiometric(true)
            assertEquals(Biometric.On, lock.state.value.biometric)

            lock.onBackground()
            clock += AUTO_LOCK_MS
            lock.onForeground()
            // The owner enrolled another finger: the Keystore refuses the key (KeyPermanentlyInvalidatedException).
            biometrics.next = BiometricResult.Invalidated
            lock.unlockWithBiometric()

            assertTrue(lock.state.value.locked, "an invalidated key never unlocks")
            assertEquals(LockMessage.BiometricInvalidated, lock.state.value.message)
            assertEquals(Biometric.Off, lock.state.value.biometric)
            assertNull(store.biometricBlob)
            assertEquals(1, biometrics.forgotten, "the dead key is deleted")

            lock.unlock("correct horse")
            assertFalse(lock.state.value.locked)
            lock.setBiometric(true)
            assertEquals(Biometric.On, lock.state.value.biometric, "it can be turned on again")
        }

    @Test
    fun aFingerprintUnlocksAndClearsFailures(): Unit =
        runBlocking {
            val lock = lockedWith("correct horse")
            lock.unlock("correct horse")
            lock.setBiometric(true)
            lock.onBackground()
            clock += AUTO_LOCK_MS
            lock.onForeground()
            lock.unlock("wrong")
            assertEquals(1, store.failures)

            biometrics.next = BiometricResult.Cancelled
            lock.unlockWithBiometric()
            assertTrue(lock.state.value.locked)

            biometrics.next = BiometricResult.Unlocked
            lock.unlockWithBiometric()
            assertFalse(lock.state.value.locked)
            assertEquals(0, store.failures)
        }

    @Test
    fun noSensorMeansNoFingerprintOption(): Unit =
        runBlocking {
            biometrics.available = false
            val lock = lockedWith("correct horse")
            assertEquals(Biometric.Unavailable, lock.state.value.biometric)
            lock.unlock("correct horse")
            lock.setBiometric(true)
            assertNull(store.biometricBlob)
        }

    @Test
    fun changingOrRemovingThePasswordNeedsTheCurrentOne(): Unit =
        runBlocking {
            val lock = lockedWith("correct horse")
            lock.unlock("correct horse")
            assertEquals(PasswordChange.TooShort, lock.setPassword("correct horse", "12345"))
            assertEquals(PasswordChange.WrongPassword, lock.setPassword("nope", "battery staple"))
            assertEquals(PasswordChange.Done, lock.setPassword("correct horse", "battery staple"))
            assertEquals(PasswordChange.WrongPassword, lock.turnOff("correct horse"))
            lock.setBiometric(true)
            assertEquals(PasswordChange.Done, lock.turnOff("battery staple"))
            assertFalse(lock.state.value.enabled)
            assertEquals(Biometric.Unavailable, lock.state.value.biometric)
            assertNull(store.password)
            assertNull(store.biometricBlob)
        }
}
