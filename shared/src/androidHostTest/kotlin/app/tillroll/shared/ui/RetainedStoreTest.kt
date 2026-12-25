package app.tillroll.shared.ui

import kotlin.test.Test
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/** When a retained value is kept and when it is dropped (ADR 0161). */
class RetainedStoreTest {
    private val store = RetainedStore()

    @Test
    fun aValueSurvivesTheLockAndIsDroppedWhenItsScreenLeavesUnlocked() {
        val first = store.getOrPut("k") { Any() }
        store.update(locked = true)
        store.release("k", since = 0, value = first)
        store.update(locked = false)
        assertSame(first, store.getOrPut("k") { Any() }, "kept across the lock")
        store.release("k", since = store.epoch, value = first)
        assertNotSame(first, store.getOrPut("k") { Any() }, "dropped when the screen left unlocked")
    }

    @Test
    fun aLateDisposeAfterUnlockKeepsTheValue() {
        val first = store.getOrPut("k") { Any() }
        store.update(locked = true)
        store.update(locked = false)
        // The old subcomposition is disposed only now, unlocked, with the epoch it was composed at.
        store.release("k", since = 0, value = first)
        assertSame(first, store.getOrPut("k") { Any() })
    }

    // Copilot review (PR 33): the closed screen's late dispose removed the reopened screen's value.
    @Test
    fun anOldScreensDisposeDoesNotDropTheReopenedScreensValue() {
        val old = store.getOrPut("k") { Any() }
        store.forget("k")
        val reopened = store.getOrPut("k") { Any() }
        store.release("k", since = store.epoch, value = old)
        assertSame(reopened, store.getOrPut("k") { Any() })
    }
}
