package app.tillroll.security

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
import app.tillroll.shared.ui.lock.AppLock
import java.lang.ref.WeakReference
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The app lock on Android: one per process. The activity calls [attach] in `onCreate`, [onStart] and [onStop].
 * ponytail: one activity; a second one would need its own attach and a process-level lifecycle.
 */
class AndroidAppLock private constructor(
    private val controller: LockController,
    private val biometrics: KeystoreBiometrics,
) : AppLock by controller {
    fun attach(activity: Activity) {
        biometrics.activity = WeakReference(activity)
    }

    fun onStart() = controller.onForeground()

    fun onStop() = controller.onBackground()

    /** Before launching the document scanner or another activity that returns: see [LockController.allowExternalActivity]. */
    fun allowExternalActivity() = controller.allowExternalActivity()

    companion object {
        @Volatile private var instance: AndroidAppLock? = null

        fun get(context: Context): AndroidAppLock =
            instance ?: synchronized(this) {
                instance ?: run {
                    val app = context.applicationContext
                    val biometrics = KeystoreBiometrics(app)
                    AndroidAppLock(
                        LockController(PrefsLockStore(app), biometrics, SystemClock::elapsedRealtime),
                        biometrics,
                    ).also { instance = it }
                }
            }
    }
}

/**
 * SharedPreferences with `commit()`, which writes a temp file and renames it, so a crash never leaves half a
 * record. The file is excluded from backup and device transfer with everything else (ADR 0052).
 */
private class PrefsLockStore(
    context: Context,
) : LockStore {
    private val prefs = context.getSharedPreferences("app_lock", Context.MODE_PRIVATE)

    override var password: PasswordRecord?
        get() = prefs.getString("password", null)?.let(PasswordRecord::decode)
        set(value) = put { if (value == null) remove("password") else putString("password", value.encode()) }

    override var failures: Int
        get() = prefs.getInt("failures", 0)
        set(value) = put { putInt("failures", value) }

    override var retryAt: Long
        get() = prefs.getLong("retryAt", 0)
        set(value) = put { putLong("retryAt", value) }

    override var biometricBlob: ByteArray?
        get() = prefs.getString("biometric", null)?.let { Base64.getDecoder().decode(it) }
        set(value) =
            put {
                if (value ==
                    null
                ) {
                    remove("biometric")
                } else {
                    putString("biometric", Base64.getEncoder().encodeToString(value))
                }
            }

    private fun put(edit: android.content.SharedPreferences.Editor.() -> Unit) {
        check(prefs.edit().apply(edit).commit()) { "app lock settings not saved" }
    }
}

/**
 * Fingerprint unlock through the framework BiometricPrompt (no androidx.biometric, which needs a FragmentActivity).
 * The key is an AES-GCM Keystore key usable only right after a strong biometric, invalidated by a new enrolment.
 * The prompt carries a [Cipher] (CryptoObject), so success means the Keystore did the decryption, not that a
 * callback said so.
 * ponytail: Android 11+ only (setAllowedAuthenticators and per-use auth parameters); older phones use the password.
 */
private class KeystoreBiometrics(
    private val context: Context,
) : Biometrics {
    var activity: WeakReference<Activity> = WeakReference(null)

    // Read on every lock state change, also at app start: a throw here would crash the app on every launch (it did
    // once, without USE_BIOMETRIC), so any failure means "no fingerprint option" and the password still works.
    override val available: Boolean
        get() =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                runCatching {
                    context
                        .getSystemService(BiometricManager::class.java)
                        ?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                }.getOrNull() == BiometricManager.BIOMETRIC_SUCCESS

    override fun enroll(onResult: (BiometricResult) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return onResult(BiometricResult.Error("needs Android 11"))
        val cipher =
            try {
                Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, generate()) }
            } catch (e: Exception) {
                return onResult(BiometricResult.Error(e.message ?: e.javaClass.simpleName))
            }
        prompt(Prompt.Enroll, cipher, onResult) { c ->
            val token = ByteArray(32).also { SecureRandom().nextBytes(it) }
            BiometricResult.Enrolled(c.iv + c.doFinal(token))
        }
    }

    override fun authenticate(
        blob: ByteArray,
        onResult: (BiometricResult) -> Unit,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return onResult(BiometricResult.Invalidated)
        val cipher =
            try {
                // A Keystore fault on getKey must not crash the lock screen (PR 27 review, minor 1).
                val key = keyStore().getKey(ALIAS, null) as SecretKey? ?: return onResult(BiometricResult.Invalidated)
                Cipher
                    .getInstance(
                        TRANSFORMATION,
                    ).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12)) }
            } catch (_: KeyPermanentlyInvalidatedException) {
                // A fingerprint was added or removed since the key was made (setInvalidatedByBiometricEnrollment).
                return onResult(BiometricResult.Invalidated)
            } catch (e: Exception) {
                return onResult(BiometricResult.Error(e.message ?: e.javaClass.simpleName))
            }
        prompt(Prompt.Unlock, cipher, onResult) { c ->
            c.doFinal(blob, 12, blob.size - 12) // throws unless the Keystore authorised this key use
            BiometricResult.Unlocked
        }
    }

    override fun forget() {
        runCatching { keyStore().deleteEntry(ALIAS) }
    }

    private enum class Prompt(
        val title: String,
    ) {
        Enroll("Turn on fingerprint unlock"),
        Unlock("Unlock Tillroll"),
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun prompt(
        kind: Prompt,
        cipher: Cipher,
        onResult: (BiometricResult) -> Unit,
        onSuccess: (Cipher) -> BiometricResult,
    ) {
        val activity = activity.get() ?: return onResult(BiometricResult.Cancelled)
        val executor = activity.mainExecutor
        val prompt =
            BiometricPrompt
                .Builder(activity)
                .setTitle(kind.title)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButton("Use password", executor) { _, _ -> onResult(BiometricResult.Cancelled) }
                .build()
        prompt.authenticate(
            BiometricPrompt.CryptoObject(cipher),
            CancellationSignal(),
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val c = result.cryptoObject?.cipher ?: return onResult(BiometricResult.Error("no cipher"))
                    onResult(runCatching { onSuccess(c) }.getOrElse { BiometricResult.Error(it.message ?: "failed") })
                }

                override fun onAuthenticationError(
                    errorCode: Int,
                    errString: CharSequence,
                ) {
                    val cancelled =
                        errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                            errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                    onResult(if (cancelled) BiometricResult.Cancelled else BiometricResult.Error(errString.toString()))
                }
            },
        )
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun generate(): SecretKey =
        KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec
                        .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .setUserAuthenticationRequired(true)
                        // 0 s: every use needs a fresh fingerprint, bound to this one operation.
                        .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                        .setInvalidatedByBiometricEnrollment(true)
                        .build(),
                )
            }.generateKey()

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private companion object {
        const val ALIAS = "tillroll-unlock-v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
