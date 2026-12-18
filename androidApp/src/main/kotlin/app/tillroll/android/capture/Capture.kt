package app.tillroll.android.capture

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.AtomicFile
import app.tillroll.android.AppData
import app.tillroll.android.Updates
import app.tillroll.capture.WalletCapture
import app.tillroll.capture.WalletNotification
import app.tillroll.capture.WalletRules
import app.tillroll.data.TillrollData
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs Wallet capture in the app process (ADR 0080): rules from the bundled `rules.json`, drafts into the encrypted
 * store. A notification that cannot be stored (store not open, a write failure) waits in `capture-pending.jsonl` and
 * is retried with the next notification and on every listener connect, so a payment is not lost to a bad moment.
 */
object Capture {
    /** Debug builds read their own notifications on this channel as Wallet payments, for the device test. */
    const val TEST_CHANNEL = "tillroll.capture.test"

    private val lock = Mutex()

    // Only touched under [lock]; tagged with the rules version it was built on.
    private var capture: Pair<Int, WalletCapture>? = null

    @Volatile
    private var rules: Pair<Int, WalletRules>? = null

    /**
     * The Wallet rules from the self-updater (ADR 0141): the bundled file or a newer signed copy, parsed again when a
     * refresh changes the version. [process] rebuilds its [WalletCapture] when the version moves.
     */
    fun rules(context: Context): Pair<Int, WalletRules> {
        val current = Updates.get(context).rules()
        rules?.takeIf { it.first == current.version }?.let { return it }
        return synchronized(this) {
            rules?.takeIf { it.first == current.version }
                ?: (current.version to WalletRules.parse(current.text)).also { rules = it }
        }
    }

    private fun testSource(context: Context) =
        (context.packageName to TEST_CHANNEL).takeIf {
            context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        }

    /** Cheap filter for the listener: only these notifications are worth a coroutine and a store open. */
    fun reads(
        context: Context,
        packageName: String,
        channel: String?,
    ) = rules(context).second.reads(packageName, channel) || testSource(context) == packageName to channel

    /** Captures [n] (null: only retry what is pending). Serialized, so the pending file has one writer. */
    suspend fun process(
        context: Context,
        n: WalletNotification?,
    ) = lock.withLock {
        val app = context.applicationContext
        val (version, walletRules) = rules(app)
        val queue = Pending.read(app) + listOfNotNull(n)
        if (queue.isEmpty()) return@withLock
        val c =
            capture?.takeIf { it.first == version }?.second ?: when (val opened = AppData.open(app)) {
                is TillrollData.Opened.Ready -> {
                    WalletCapture(walletRules, opened.data.expenses, opened.data.accounts, testSource(app))
                        .also { capture = version to it }
                }

                is TillrollData.Opened.KeyLost -> {
                    null.also {
                        CaptureLog.append(
                            app,
                            "store-key-lost",
                            mapOf("reason" to opened.reason),
                        )
                    }
                }

                is TillrollData.Opened.Unavailable -> {
                    null.also { CaptureLog.append(app, "store-unavailable", mapOf("reason" to opened.reason)) }
                }
            }
        if (c == null) {
            Pending.write(app, queue)
            return@withLock
        }
        val left =
            queue.filter { item ->
                try {
                    if (c.capture(item) == WalletCapture.Outcome.Unparsed) {
                        CaptureLog.append(
                            app,
                            "unparsed",
                            mapOf(
                                "postTime" to item.postTime,
                                "channel" to item.channel,
                                "title" to item.title,
                                "text" to item.text,
                            ),
                        )
                    }
                    false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    CaptureLog.append(app, "store-error", mapOf("postTime" to item.postTime, "error" to e.toString()))
                    true
                }
            }
        Pending.write(app, left)
    }

    /** Notifications waiting for the store, one JSON object a line, written atomically. */
    private object Pending {
        private val json = Json { ignoreUnknownKeys = true }

        private fun file(context: Context) = AtomicFile(File(context.filesDir, "capture-pending.jsonl"))

        fun read(context: Context): List<WalletNotification> {
            val f = file(context)
            if (!f.baseFile.exists()) return emptyList()
            return String(f.readFully())
                .lines()
                .filter(String::isNotBlank)
                .mapNotNull { runCatching { json.decodeFromString<WalletNotification>(it) }.getOrNull() }
        }

        fun write(
            context: Context,
            items: List<WalletNotification>,
        ) {
            val f = file(context)
            if (items.isEmpty()) {
                f.delete()
                return
            }
            val out = f.startWrite()
            try {
                out.write(items.joinToString("\n") { json.encodeToString(it) }.toByteArray())
                f.finishWrite(out)
            } catch (e: Exception) {
                f.failWrite(out)
                throw e
            }
        }
    }
}
