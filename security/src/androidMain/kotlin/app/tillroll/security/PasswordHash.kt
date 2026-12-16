package app.tillroll.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** A stored password: PBKDF2-HMAC-SHA256 of the password with its own salt. The iteration count is stored so it can grow. */
class PasswordRecord(
    val iterations: Int,
    val salt: ByteArray,
    val hash: ByteArray,
) {
    fun encode(): String = "$iterations:${b64.encodeToString(salt)}:${b64.encodeToString(hash)}"

    companion object {
        private val b64 = Base64.getEncoder()

        fun decode(s: String): PasswordRecord? {
            val parts = s.split(':')
            if (parts.size != 3) return null
            return runCatching {
                PasswordRecord(
                    parts[0].toInt(),
                    Base64.getDecoder().decode(parts[1]),
                    Base64.getDecoder().decode(parts[2]),
                )
            }.getOrNull()
        }
    }
}

/**
 * Password hashing with the platform's PBKDF2 (no extra dependency; Argon2 would need one). 600,000 iterations is
 * OWASP's 2023 figure for PBKDF2-HMAC-SHA256: about a second on a phone, so callers run it off the main thread.
 */
class PasswordHash(
    private val iterations: Int = 600_000,
) {
    private val random = SecureRandom()

    fun hash(password: String): PasswordRecord {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        return PasswordRecord(iterations, salt, derive(password, salt, iterations))
    }

    fun verify(
        password: String,
        record: PasswordRecord,
    ): Boolean = MessageDigest.isEqual(derive(password, record.salt, record.iterations), record.hash)

    private fun derive(
        password: String,
        salt: ByteArray,
        iterations: Int,
    ): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
