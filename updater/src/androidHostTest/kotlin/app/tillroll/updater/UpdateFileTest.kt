package app.tillroll.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class UpdateFileTest {
    private val prefix = "https://github.com/cef62/tillroll/releases/download/"
    private val sha = "a".repeat(64)

    private fun file(
        versionCode: Long = 2000,
        url: String = "${prefix}v0.2.0/tillroll-0.2.0.apk",
        sha256: String = sha,
        size: Long = 10,
    ) = """{"version":"0.2.0","versionCode":$versionCode,"url":"$url","sha256":"$sha256","size":$size,"extra":1}"""

    @Test
    fun newerVersionIsAnUpdate() {
        val update = parseUpdateFile(file(), installedVersionCode = 1000, downloadPrefix = prefix)
        assertEquals("0.2.0", update?.version)
        assertEquals(2000, update?.versionCode)
    }

    @Test
    fun sameOrOlderVersionIsNoUpdate() {
        assertNull(parseUpdateFile(file(), 2000, prefix))
        assertNull(parseUpdateFile(file(), 3000, prefix))
    }

    @Test
    fun badFilesAreRejected() {
        val bad =
            listOf(
                "not json",
                """{"version":"0.2.0"}""",
                file(sha256 = "A".repeat(64)),
                file(sha256 = "a".repeat(63)),
                file(size = 0),
                file(size = MAX_APK_BYTES + 1),
                file(url = "https://evil.example/tillroll.apk"),
                file(url = "http://github.com/cef62/tillroll/releases/download/v0.2.0/a.apk"),
                file(url = "$prefix../../../other/releases/download/a.apk"),
                file(url = "https://github.com/cef62/tillroll/releases/downloadx/a.apk"),
            )
        for (text in bad) {
            assertFailsWith<UpdateRejected>(text) { parseUpdateFile(text, 1000, prefix) }
        }
    }
}
