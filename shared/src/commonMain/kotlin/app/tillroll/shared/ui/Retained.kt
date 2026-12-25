package app.tillroll.shared.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * State that outlives the app lock (ADR 0161). While locked, `App` composes only the lock screen, so every screen
 * leaves the composition and its `remember`ed state is gone; a scan or a half-typed expense would be lost. Values
 * kept here stay while the lock is the reason the screen left, and are dropped when it left for any other reason
 * (popped, closed). The holder lives as long as the activity's composition: process death still loses them.
 */
class RetainedStore {
    private val values = mutableMapOf<String, Any?>()
    private var locked = false

    /** Counts lock engagements; a screen composed before the latest one left because of the lock. */
    internal var epoch = 0
        private set

    /** Called by `App` while composing, before the screens leave or return. */
    fun update(locked: Boolean) {
        if (locked && !this.locked) epoch++
        this.locked = locked
    }

    internal fun <T> getOrPut(
        key: String,
        init: () -> T,
    ): T {
        @Suppress("UNCHECKED_CAST")
        return values.getOrPut(key, init) as T
    }

    /** Drops [key] now: the screen closed itself, so a new one with the same key starts fresh. */
    fun forget(key: String) {
        values.remove(key)
    }

    /**
     * A screen composed at [since] left. Its value stays if the lock engaged since then: Compose may dispose a
     * subcomposition (a Scaffold's content) only after unlocking, when the lock no longer shows (review, PR 33).
     */
    internal fun release(
        key: String,
        since: Int,
        value: Any?,
    ) {
        // Only its own value: a screen reopened during the old one's exit animation holds a newer one (PR 33).
        if (!locked && since == epoch && values[key] === value) values.remove(key)
    }
}

val LocalRetainedStore = staticCompositionLocalOf<RetainedStore?> { null }

/**
 * Like `remember`, but the value survives the app lock (see [RetainedStore]). [key] names the screen's state and
 * must be unique among the screens composed at once. Without a store (tests, previews) it is plain `remember`.
 */
@Composable
fun <T> rememberRetained(
    key: String,
    init: () -> T,
): T {
    val store = LocalRetainedStore.current ?: return remember(key) { init() }
    val since = remember(store, key) { store.epoch }
    val value = remember(store, key) { store.getOrPut(key, init) }
    DisposableEffect(store, key) { onDispose { store.release(key, since, value) } }
    return value
}

/**
 * Wraps [close] so that closing the screen also drops its retained value at once. A screen that closes itself (Save,
 * its Back button) can still be composed during the exit animation; without this, a new screen opened meanwhile with
 * the same key would get the old state (review round 2, PR 33).
 */
@Composable
fun rememberClosing(
    key: String,
    close: () -> Unit,
): () -> Unit {
    val store = LocalRetainedStore.current
    val current by rememberUpdatedState(close)
    // Once only: a save finishing after Back must not clear a reopened screen's state or pop its route (PR 33).
    val closed = remember(store, key) { BooleanArray(1) }
    return remember(store, key) {
        {
            if (!closed[0]) {
                closed[0] = true
                store?.forget(key)
                current()
            }
        }
    }
}
