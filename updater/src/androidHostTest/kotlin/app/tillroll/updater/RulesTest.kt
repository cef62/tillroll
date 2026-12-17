package app.tillroll.updater

import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.cert.CertificateFactory
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RulesTest {
    private val key = newKey()
    private val dir = createTempDirectory("rules").toFile()
    private var bundled = rules(version = 1)
    private val store = RulesStore(dir, { bundled }, listOf(key.public))

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun signedNewerFileIsUsed() {
        val v2 = rules(version = 2)
        assertEquals(RulesStore.Result.Installed, store.install(v2, sign(v2)))
        assertEquals(2, store.current().version)
        assertEquals(v2.decodeToString(), store.current().text)
    }

    @Test
    fun tamperedFileIsRejected() {
        val v2 = rules(version = 2)
        val sig = sign(v2)
        val tampered = rules(version = 2, payload = "evil")
        assertEquals(RulesStore.Result.Rejected, store.install(tampered, sig))
        // One flipped bit in the data or the signature is enough.
        assertEquals(RulesStore.Result.Rejected, store.install(v2.flipLastBit(), sig))
        assertEquals(RulesStore.Result.Rejected, store.install(v2, sig.flipLastBit()))
        assertEquals(RulesStore.Result.Rejected, store.install(v2, ByteArray(0)))
        assertEquals(1, store.current().version)
    }

    @Test
    fun fileSignedByAnotherKeyIsRejected() {
        val v2 = rules(version = 2)
        assertEquals(RulesStore.Result.Rejected, store.install(v2, sign(v2, newKey())))
    }

    @Test
    fun olderOrEqualVersionCannotRollBack() {
        val v3 = rules(version = 3)
        store.install(v3, sign(v3))
        val v2 = rules(version = 2)
        assertEquals(RulesStore.Result.NotNewer, store.install(v2, sign(v2)))
        assertEquals(RulesStore.Result.NotNewer, store.install(v3, sign(v3)))
        assertEquals(3, store.current().version)
    }

    @Test
    fun unknownFormatIsRejected() {
        val future = """{"format":2,"version":9}""".encodeToByteArray()
        assertEquals(RulesStore.Result.Rejected, store.install(future, sign(future)))
    }

    @Test
    fun fileChangedInStorageIsIgnored() {
        val v2 = rules(version = 2)
        store.install(v2, sign(v2))
        File(dir, "v2/rules.json").writeBytes(rules(version = 2, payload = "evil"))
        assertEquals(1, store.current().version)
    }

    @Test
    fun unreadableNewerCopyFallsBackToTheValidOne() {
        val v2 = rules(version = 2)
        store.install(v2, sign(v2))
        File(dir, "v3/rules.json").mkdirs() // a folder where the file should be: reading it throws
        assertEquals(2, store.current().version)
    }

    @Test
    fun newerBundledCopyWinsAfterAnAppUpdate() {
        val v2 = rules(version = 2)
        store.install(v2, sign(v2))
        bundled = rules(version = 4)
        assertEquals(4, store.current().version)
    }

    @Test
    fun signedFileTheParsersRejectIsNotUsed() {
        var parserOk = false
        val picky = RulesStore(dir, { bundled }, listOf(key.public)) { parserOk }
        val v2 = rules(version = 2)
        assertEquals(RulesStore.Result.Rejected, picky.install(v2, sign(v2)))
        parserOk = true
        assertEquals(RulesStore.Result.Installed, picky.install(v2, sign(v2)))
        // A later parser that no longer reads the stored file falls back to the bundled copy.
        parserOk = false
        assertEquals(1, picky.current().version)
    }

    @Test
    fun parseNeedsFormatAndPositiveVersion() {
        assertNull(Rules.parse("[]".encodeToByteArray()))
        assertNull(Rules.parse("""{"format":1}""".encodeToByteArray()))
        assertNull(Rules.parse("""{"format":1,"version":0}""".encodeToByteArray()))
        assertNull(Rules.parse("""{"format":"1","version":"x"}""".encodeToByteArray()))
        // The repo file: any positive version (rules.yml bumps it on each publish).
        assertTrue((Rules.parse(File("../rules/rules.json").readBytes())?.version ?: 0) >= 1)
    }

    /** scripts/sign-rules.sh output (openssl, throwaway key) verifies in Java, and only unchanged. */
    @Test
    fun opensslSignatureFromSignRulesScriptVerifies() {
        val fixtures = File("src/androidHostTest/fixtures/rules")
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(File(fixtures, "cert.pem").inputStream())
        val data = File(fixtures, "rules.json").readBytes()
        val sig = File(fixtures, "rules.json.sig").readBytes()
        assertTrue(Rules.isSigned(data, sig, listOf(cert.publicKey)))
        assertFalse(Rules.isSigned(data.flipLastBit(), sig, listOf(cert.publicKey)))
        assertFalse(Rules.isSigned(data, sig, listOf(key.public)))
    }

    private fun rules(
        version: Int,
        payload: String = "ok",
    ) = """{"format":1,"version":$version,"wallet":{"p":"$payload"}}""".encodeToByteArray()

    private fun sign(
        data: ByteArray,
        with: KeyPair = key,
    ): ByteArray =
        Signature.getInstance("SHA256withRSA").run {
            initSign(with.private)
            update(data)
            sign()
        }

    private fun ByteArray.flipLastBit() = copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }

    private companion object {
        fun newKey(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    }
}
