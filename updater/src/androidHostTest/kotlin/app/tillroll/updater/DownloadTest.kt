package app.tillroll.updater

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadTest {
    private val body = ByteArray(200_000) { (it % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(body).toHex()
    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/apk") { ex ->
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            createContext("/missing") { ex ->
                ex.sendResponseHeaders(404, -1)
                ex.close()
            }
            start()
        }
    private val base = "http://127.0.0.1:${server.address.port}"
    private val file = File.createTempFile("update", ".apk")

    @AfterTest
    fun stop() {
        server.stop(0)
        file.delete()
    }

    @Test
    fun matchingHashKeepsTheFile() {
        downloadVerified("$base/apk", file, body.size.toLong(), sha)
        assertContentEquals(body, file.readBytes())
    }

    @Test
    fun wrongHashDeletesTheFile() {
        assertFailsWith<UpdateRejected> { downloadVerified("$base/apk", file, body.size.toLong(), "0".repeat(64)) }
        assertFalse(file.exists())
    }

    @Test
    fun bodyOverTheLimitIsRefusedAndDeleted() {
        assertFailsWith<DownloadFailed> { downloadVerified("$base/apk", file, body.size - 1L, sha) }
        assertFalse(file.exists())
        assertFailsWith<DownloadFailed> { fetch("$base/apk", 1000) }
    }

    @Test
    fun httpErrorsAndNoServerAreNetworkFailures() {
        assertFailsWith<DownloadFailed> { fetch("$base/missing", 1000) }
        server.stop(0)
        assertFailsWith<DownloadFailed> { fetch("$base/apk", 1000) }
    }

    @Test
    fun fetchReturnsTheBody() {
        assertTrue(fetch("$base/apk", body.size.toLong()).contentEquals(body))
    }
}
