package app.tillroll.data

import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Attachment bytes in app-private storage, each file AES-256-GCM encrypted: 12-byte random IV, then ciphertext. */
class AttachmentVault(
    private val dir: File,
    fileKey: ByteArray,
) {
    private val key = SecretKeySpec(fileKey, "AES")
    private val random = SecureRandom()

    fun put(
        id: String,
        plain: ByteArray,
    ) {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val c =
            Cipher
                .getInstance(
                    "AES/GCM/NoPadding",
                ).apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        // The id is authenticated too, so swapping two encrypted files is detected.
        c.updateAAD(id.encodeToByteArray())
        writeAtomically(file(id), iv + c.doFinal(plain))
    }

    fun get(id: String): ByteArray? {
        val f = file(id)
        if (!f.exists()) return null
        val blob = f.readBytes()
        val c =
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12))
            }
        c.updateAAD(id.encodeToByteArray())
        return c.doFinal(blob, 12, blob.size - 12)
    }

    fun delete(id: String) {
        file(id).delete()
    }

    fun file(id: String): File {
        require(Regex("[A-Za-z0-9-]+").matches(id)) { "bad id $id" }
        return File(dir, "$id.bin")
    }
}
