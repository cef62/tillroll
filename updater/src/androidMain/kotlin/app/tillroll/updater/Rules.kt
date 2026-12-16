package app.tillroll.updater

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.PublicKey
import java.security.Signature

/**
 * The parsing rules file `rules/rules.json` (ADR 0141). `format` and `version` are the updater's; the rest belongs
 * to the parsers (lane 2A's `wallet`). The APK bundles one copy; a newer copy can be fetched with its detached
 * signature `rules.json.sig` (SHA256withRSA by the release key, made by `scripts/sign-rules.sh`).
 */
object Rules {
    /** The only rules format this build understands. A newer format waits for an app update. */
    const val FORMAT = 1

    /** Largest rules file the app accepts. */
    const val MAX_BYTES = 1024L * 1024

    data class Loaded(
        val version: Int,
        val text: String,
    )

    /** Reads format and version; null when [bytes] is not a rules file this build can use. */
    fun parse(bytes: ByteArray): Loaded? {
        val text = bytes.decodeToString()
        val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val format = runCatching { root["format"]?.jsonPrimitive?.intOrNull }.getOrNull()
        val version = runCatching { root["version"]?.jsonPrimitive?.intOrNull }.getOrNull()
        if (format != FORMAT || version == null || version < 1) return null
        return Loaded(version, text)
    }

    /** True when one of [keys] signed [data]. Any error (bad key, garbage signature) is a rejection. */
    fun isSigned(
        data: ByteArray,
        signature: ByteArray,
        keys: List<PublicKey>,
    ): Boolean =
        keys.any { key ->
            runCatching {
                Signature.getInstance("SHA256withRSA").run {
                    initVerify(key)
                    update(data)
                    verify(signature)
                }
            }.getOrDefault(false)
        }
}

/**
 * The rules in use: the bundled copy, or a downloaded copy with a higher version whose signature checks against
 * [keys] (the app's own signing certificates). Signatures are checked on every load, not only on download, so a
 * file changed in app storage is ignored too. [accepts] is the parsers' own check of the full text: a signed file
 * they cannot read never replaces a working bundled copy.
 */
class RulesStore(
    private val dir: File,
    private val bundled: () -> ByteArray,
    private val keys: List<PublicKey>,
    private val accepts: (String) -> Boolean = { true },
) {
    private val data = File(dir, "rules.json")
    private val sig = File(dir, "rules.json.sig")

    enum class Result { Installed, NotNewer, Rejected }

    fun current(): Rules.Loaded {
        val base = Rules.parse(bundled()) ?: error("bundled rules.json is not format ${Rules.FORMAT}")
        return downloaded()?.takeIf { it.version > base.version } ?: base
    }

    /**
     * Keeps [bytes] when [signature] checks out and its version is higher than [current]. A valid but older file
     * is refused, so a replayed old file cannot roll back a fix.
     */
    fun install(
        bytes: ByteArray,
        signature: ByteArray,
    ): Result {
        if (!Rules.isSigned(bytes, signature, keys)) return Result.Rejected
        val candidate = Rules.parse(bytes)?.takeIf { accepts(it.text) } ?: return Result.Rejected
        if (candidate.version <= current().version) return Result.NotNewer
        dir.mkdirs()
        // Each file is replaced atomically by rename. A crash between the two renames leaves a pair whose
        // signature fails, which current() ignores until the next refresh.
        replace(sig, signature)
        replace(data, bytes)
        return Result.Installed
    }

    private fun downloaded(): Rules.Loaded? {
        if (!data.isFile || !sig.isFile) return null
        val bytes = data.readBytes()
        if (!Rules.isSigned(bytes, sig.readBytes(), keys)) return null
        return Rules.parse(bytes)?.takeIf { accepts(it.text) }
    }

    private fun replace(
        target: File,
        bytes: ByteArray,
    ) {
        val tmp = File(dir, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw java.io.IOException("cannot replace $target")
        }
    }
}
