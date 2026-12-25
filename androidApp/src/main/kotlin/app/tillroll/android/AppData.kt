package app.tillroll.android

import android.content.Context
import android.util.Log
import app.tillroll.backup.BackupFolder
import app.tillroll.backup.Restored
import app.tillroll.data.TillrollData
import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetId
import app.tillroll.shared.domain.BudgetRepository
import app.tillroll.spending.AlertingExpenses
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import app.tillroll.backup.restore as restoreStore

/**
 * The open store (ADR 0040, 0052) as every writer sees it: [expenses] raises the budget alert notification after each
 * save (ADR 0150), so capture, scan and the expense form all alert without calling the budget logic. [data] is the
 * plain store, for backup and restore, which must not alert.
 */
class Store(
    val data: TillrollData,
    alerts: BudgetAlerts,
) {
    val expenses =
        AlertingExpenses(data.expenses, data.budgets, onLowered = { l ->
            l.forEach { alerts.withdraw(it.budget.id) }
        }) { alerts.show(it, data.categories) }
    val attachments get() = data.attachments
    val categories get() = data.categories
    val accounts get() = data.accounts

    /** A changed or deleted limit takes back its alert: the old one may no longer hold (the dashboard shows the rest). */
    val budgets: BudgetRepository =
        object : BudgetRepository by data.budgets {
            override suspend fun upsert(budget: Budget) =
                data.budgets.upsert(budget).also { alerts.withdraw(budget.id) }

            override suspend fun delete(id: BudgetId) = data.budgets.delete(id).also { alerts.withdraw(id) }
        }
}

/** Where the process's store stands. A new [Ready] (after a restore) holds a new [Store]: drop the old one. */
sealed interface StoreState {
    data object Opening : StoreState

    class Ready(
        val store: Store,
    ) : StoreState

    /** The data key is lost (ADR 0040): nothing was changed, and only a restore (ADR 0120) brings the data back. */
    class KeyLost(
        val reason: String,
    ) : StoreState

    class Unavailable(
        val reason: String,
    ) : StoreState

    /** A restore is erasing and refilling the store. */
    data object Restoring : StoreState
}

/**
 * The process's one store holder (ADR 0150), shared by the UI, the Wallet listener and background writes, which run in
 * the same process. The store opens on first use: the UI asks only once the app is unlocked, the listener whenever a
 * payment arrives. A failed open is not cached: the next call tries again.
 */
object AppData {
    private val lock = Mutex()
    private val current = MutableStateFlow<StoreState>(StoreState.Opening)

    val state: StateFlow<StoreState> = current.asStateFlow()

    /**
     * For writes that must finish even when the component that started them is gone (a listener unbound, a screen
     * left right after Save). A failure (a full disk) is logged instead of crashing the process, which would also stop
     * the listener.
     */
    val scope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.IO +
                CoroutineExceptionHandler { _, e -> Log.e("Tillroll", "background work failed", e) },
        )

    /** The ready store, opening it if needed (Keystore and SQLCipher work runs on IO). Waits while a restore runs. */
    suspend fun open(context: Context): StoreState =
        lock.withLock {
            (current.value as? StoreState.Ready)?.let { return@withLock it }
            openLocked(context.applicationContext)
        }

    /**
     * Runs [block] with the store as [open] gives it, holding the lock throughout, so a restore cannot erase or close
     * the store while [block] writes to it: it waits, and [block] never writes into a store about to be wiped. For the
     * Wallet listener, whose payment must not be lost; [block] must not call [open] or [restore] (the lock is not
     * reentrant).
     */
    suspend fun <T> withOpen(
        context: Context,
        block: suspend (StoreState) -> T,
    ): T =
        lock.withLock {
            block((current.value as? StoreState.Ready) ?: openLocked(context.applicationContext))
        }

    private suspend fun openLocked(app: Context): StoreState {
        val opened =
            when (val o = withContext(Dispatchers.IO) { TillrollData.open(app) }) {
                is TillrollData.Opened.Ready -> StoreState.Ready(Store(o.data, BudgetAlerts(app)))
                is TillrollData.Opened.KeyLost -> StoreState.KeyLost(o.reason)
                is TillrollData.Opened.Unavailable -> StoreState.Unavailable(o.reason)
            }
        // The release update check (scripts/upgrade-check.sh) reads this line: an update must open the same store.
        // Plain words, not class names, which R8 renames.
        Log.i(
            "Tillroll",
            when (opened) {
                is StoreState.Ready -> "store open: ready"
                is StoreState.KeyLost -> "store open: key lost"
                else -> "store open: unavailable"
            },
        )
        current.value = opened
        return opened
    }

    /**
     * Erases the store and restores the export in [folder] (ADR 0120), whether the store is open or its key is lost.
     * Holds the lock throughout, so the listener waits and saves its payment into the restored store. The user has
     * confirmed before this is called: the old data is gone afterwards, unless the folder holds no export, in which
     * case nothing is erased and the old store opens again.
     */
    suspend fun restore(
        context: Context,
        folder: BackupFolder,
    ): Restored =
        lock.withLock {
            val app = context.applicationContext
            val old = current.value as? StoreState.Ready
            current.value = StoreState.Restoring
            withContext(Dispatchers.IO) {
                if (old != null) {
                    // ponytail: screens drop the old store on their next frame; this pause lets them stop reading it
                    // before it closes. A read that still lands on the closed store fails that one screen's query.
                    delay(RELEASE_MS)
                    old.store.data.close()
                }
                val result =
                    try {
                        restoreStore(app, folder)
                    } catch (e: Throwable) {
                        // A failure mid-restore leaves the restore-pending marker; reopen whatever is there now, even
                        // when cancelled, so the state never stays at Restoring.
                        withContext(NonCancellable) { openLocked(app) }
                        throw e
                    }
                when (result) {
                    is Restored.Done -> {
                        // The old store's alerts say nothing about the restored data.
                        BudgetAlerts(app).withdrawAll()
                        current.value = StoreState.Ready(Store(result.data, BudgetAlerts(app)))
                    }
                    is Restored.NothingToRestore -> openLocked(app)
                    is Restored.Failed -> current.value = StoreState.Unavailable(result.reason)
                }
                result
            }
        }

    private const val RELEASE_MS = 500L
}
