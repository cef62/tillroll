package app.tillroll.updater

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** No network, an HTTP error, or a body over its limit. */
class DownloadFailed(
    message: String,
) : IOException(message)

/** Reads [url] into memory; for the small update and rules files. */
fun fetch(
    url: String,
    maxBytes: Long,
): ByteArray = ByteArrayOutputStream().also { out -> open(url).use { copyLimited(it, out, maxBytes) } }.toByteArray()

/**
 * Downloads [url] to [file] and returns its SHA-256 (lowercase hex). The file is deleted when the download fails
 * or [expectedSha256] does not match, so a partial or tampered APK never stays in the cache.
 */
fun downloadVerified(
    url: String,
    file: File,
    maxBytes: Long,
    expectedSha256: String,
) {
    val digest = MessageDigest.getInstance("SHA-256")
    try {
        open(url).use { input ->
            file.outputStream().use { out ->
                copyLimited(input, out, maxBytes) { buf, n -> digest.update(buf, 0, n) }
            }
        }
        val actual = digest.digest().toHex()
        if (actual != expectedSha256) throw UpdateRejected("SHA-256 $actual does not match $expectedSha256")
    } catch (e: Exception) {
        file.delete()
        throw e
    }
}

private fun open(url: String): InputStream {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 15_000
    connection.readTimeout = 30_000
    // GitHub release downloads redirect to its asset host; HttpURLConnection follows https -> https only.
    connection.instanceFollowRedirects = true
    val code =
        try {
            connection.responseCode
        } catch (e: IOException) {
            throw DownloadFailed("$url: ${e.message}")
        }
    if (code != HttpURLConnection.HTTP_OK) {
        connection.disconnect()
        throw DownloadFailed("$url: HTTP $code")
    }
    return connection.inputStream
}

internal fun copyLimited(
    input: InputStream,
    out: OutputStream,
    maxBytes: Long,
    onChunk: (ByteArray, Int) -> Unit = { _, _ -> },
) {
    val buf = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val n = input.read(buf)
        if (n < 0) return
        total += n
        if (total > maxBytes) throw DownloadFailed("body is larger than $maxBytes bytes")
        onChunk(buf, n)
        out.write(buf, 0, n)
    }
}

internal fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
