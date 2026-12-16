package app.tillroll.security

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PasswordHashTest {
    private val hasher = PasswordHash(iterations = 1_000)

    @Test
    fun onlyTheSamePasswordVerifies() {
        val record = hasher.hash("correct horse")
        assertTrue(hasher.verify("correct horse", record))
        assertFalse(hasher.verify("Correct horse", record))
        assertFalse(hasher.verify("correct horse ", record))
        assertFalse(hasher.verify("", record))
    }

    @Test
    fun eachHashHasItsOwnSalt() {
        val a = hasher.hash("same")
        val b = hasher.hash("same")
        assertFalse(a.salt.contentEquals(b.salt))
        assertFalse(a.hash.contentEquals(b.hash))
    }

    @Test
    fun aRecordRoundTripsAndKeepsItsIterationCount() {
        val record = hasher.hash("pässwörd ✓")
        val back = PasswordRecord.decode(record.encode())!!
        assertEquals(1_000, back.iterations)
        assertContentEquals(record.hash, back.hash)
        // A stronger default later still verifies old records with their own count.
        assertTrue(PasswordHash(iterations = 2_000).verify("pässwörd ✓", back))
        assertNull(PasswordRecord.decode("garbage"))
    }

    @Test
    fun theDefaultIsOwaspStrength() {
        assertEquals(600_000, PasswordHash().hash("x").iterations)
    }
}
