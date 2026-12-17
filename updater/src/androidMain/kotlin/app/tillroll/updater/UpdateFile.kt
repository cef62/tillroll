package app.tillroll.updater

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.net.URI

/**
 * `update.json`, published with every GitHub Release next to the APK (ADR 0140):
 * `{"version":"0.2.0","versionCode":2000,"url":"https://…/tillroll-0.2.0.apk","sha256":"…","size":123}`.
 */
@Serializable
data class UpdateFile(
    val version: String,
    val versionCode: Long,
    val url: String,
    val sha256: String,
    val size: Long,
)

/** The update file or the APK failed a check. Nothing is installed; downloaded bytes are deleted. */
class UpdateRejected(
    message: String,
) : Exception(message)

/** Largest APK the updater downloads: guards the cache against a wrong or hostile size. */
const val MAX_APK_BYTES = 200L * 1024 * 1024

private val json = Json { ignoreUnknownKeys = true }
private val sha256Hex = Regex("[0-9a-f]{64}")

/**
 * Parses [text] and returns the update to install, or null when it is not newer than [installedVersionCode].
 * The APK must come from under [downloadPrefix] (the repository's release downloads), so a tampered update file
 * cannot point the app at another host.
 */
fun parseUpdateFile(
    text: String,
    installedVersionCode: Long,
    downloadPrefix: String,
): UpdateFile? {
    val update =
        try {
            json.decodeFromString<UpdateFile>(text)
        } catch (e: SerializationException) {
            throw UpdateRejected("update file is not valid: ${e.message}")
        } catch (e: IllegalArgumentException) {
            throw UpdateRejected("update file is not valid: ${e.message}")
        }
    if (!sha256Hex.matches(update.sha256)) throw UpdateRejected("sha256 is not 64 lowercase hex digits")
    if (update.size !in 1..MAX_APK_BYTES) throw UpdateRejected("size ${update.size} is out of range")
    // normalize() folds "..", so ".../download/../../other" cannot escape the prefix.
    val url = runCatching { URI(update.url).normalize().toString() }.getOrNull()
    if (url == null || !url.startsWith(downloadPrefix)) throw UpdateRejected("APK URL is outside $downloadPrefix")
    return update.takeIf { it.versionCode > installedVersionCode }
}
