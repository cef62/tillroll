package app.tillroll.android

import android.content.Context
import app.tillroll.data.TillrollData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The process's one encrypted store (ADR 0040, 0052), opened on first use and shared by the UI and the Wallet
 * listener, which run in the same process. A failed open is not cached: the next call tries again.
 */
object AppData {
    private val lock = Mutex()
    private var ready: TillrollData? = null

    /** For writes that must finish even when the component that started them is gone (a listener unbound). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun open(context: Context): TillrollData.Opened =
        lock.withLock {
            ready?.let { return@withLock TillrollData.Opened.Ready(it) }
            TillrollData.open(context).also { if (it is TillrollData.Opened.Ready) ready = it.data }
        }
}
