package app.tillroll.data

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/**
 * Envelope encryption. A non-exportable AES-256-GCM key in the Android Keystore wraps a random 64-byte data key:
 * bytes 0-31 are the SQLCipher raw key, bytes 32-63 the attachment file key. The wrapped blob lives in `noBackupFilesDir`.
 *
 * Only one Keystore operation per app start (unwrap); the hot path (SQLCipher, images) uses the data key in memory,
 * so StrongBox's slowness never reaches it. No user authentication: the payment listener must write in the
 * background with the phone locked.
 *
 * ponytail: losing the Keystore key (factory reset, app data cleared, a vendor Keystore bug) loses the database;
 * the open export (ADR 0051) is the only recovery. Step 2E must make export easy and regular.
 */
class DataKey private constructor(
    private val bytes: ByteArray,
) {
    /** SQLCipher raw-key form `x'<64 hex>'`: skips SQLCipher's PBKDF2, which only matters for typed passwords. */
    val dbPassphrase: ByteArray get() = ("x'" + bytes.copyOfRange(0, 32).toHex() + "'").encodeToByteArray()

    /** Encrypts attachment files (ADR 0040: "bytes 32-63 encrypt images"). */
    val fileKey: ByteArray get() = bytes.copyOfRange(32, 64)

    /** Whether the wrapping key lives in StrongBox; diagnostic only. */
    var strongBox: Boolean = false
        private set

    companion object {
        private const val ALIAS = "tillroll-data-key-v1"
        private const val BLOB = "datakey-v1.bin"

        /**
         * The data key, or null when it is gone but must not be replaced: [create] false means a database already
         * exists, and a new key could never open it (ADR 0052). Synchronized: two first-run callers would each
         * generate a key under the same alias and one would keep a data key that is not in the final blob.
         * ponytail: process-wide lock only; the app opens the store once.
         */
        @Synchronized
        fun load(
            context: Context,
            create: Boolean,
        ): DataKey? {
            val blob = File(context.noBackupFilesDir, BLOB)
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing = ks.getKey(ALIAS, null) as SecretKey?
            if (existing != null && blob.exists()) {
                return DataKey(unwrap(existing, blob.readBytes())).also { it.strongBox = isStrongBox(existing) }
            }
            if (!create) return null
            val (key, strong) = generate()
            val data = ByteArray(64).also { SecureRandom().nextBytes(it) }
            writeAtomically(blob, wrap(key, data))
            return DataKey(data).also { it.strongBox = strong }
        }

        /** Test hook: forget the key and the blob, as a fresh install would. */
        fun destroy(context: Context) {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)
            File(context.noBackupFilesDir, BLOB).delete()
        }

        // Reports a reloaded key's backing too (review comment on PR #11). Before API 31 it is unknown: false.
        private fun isStrongBox(key: SecretKey): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
            // Diagnostic only: never let it break loading the key.
            return runCatching {
                val info =
                    SecretKeyFactory
                        .getInstance(key.algorithm, "AndroidKeyStore")
                        .getKeySpec(key, KeyInfo::class.java) as KeyInfo
                info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX
            }.getOrDefault(false)
        }

        private fun generate(): Pair<SecretKey, Boolean> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                try {
                    return generate(strongBox = true) to true
                } catch (_: StrongBoxUnavailableException) {
                    // No secure element: the TEE-backed Keystore below is the fallback.
                }
            }
            return generate(strongBox = false) to false
        }

        private fun generate(strongBox: Boolean): SecretKey {
            val spec =
                KeyGenParameterSpec
                    .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
            if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) spec.setIsStrongBoxBacked(true)
            return KeyGenerator
                .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                .apply { init(spec.build()) }
                .generateKey()
        }

        private fun wrap(
            key: SecretKey,
            data: ByteArray,
        ): ByteArray {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            return c.iv + c.doFinal(data) // the Keystore picks the 12-byte IV
        }

        private fun unwrap(
            key: SecretKey,
            blob: ByteArray,
        ): ByteArray {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12))
            return c.doFinal(blob, 12, blob.size - 12)
        }
    }
}

/** Write to a temp file, then rename, so a crash mid-write never leaves a torn file. */
fun writeAtomically(
    file: File,
    bytes: ByteArray,
) {
    file.parentFile?.mkdirs()
    val tmp = File(file.parentFile, file.name + ".tmp")
    tmp.outputStream().use {
        it.write(bytes)
        it.fd.sync()
    }
    check(tmp.renameTo(file)) { "rename failed: $file" }
}

private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
