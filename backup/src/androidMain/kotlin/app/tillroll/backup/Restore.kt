package app.tillroll.backup

import android.content.Context
import app.tillroll.data.TillrollData

/** [Backup] over the encrypted store. */
fun Backup(data: TillrollData) = Backup(data.expenses, data.attachments, data.categories, data.accounts, data.budgets)

sealed interface Restored {
    /** The new store holds the export; [data] is open and the caller owns it. */
    class Done(
        val data: TillrollData,
        val report: ImportReport,
    ) : Restored

    /** The folder holds no export (wrong folder, every file unreadable): nothing was erased. */
    class NothingToRestore(
        val problems: List<Problem>,
    ) : Restored

    /** The old store was erased but a new one did not open (Keystore failure): run [restore] again later. */
    class Failed(
        val reason: String,
    ) : Restored
}

/**
 * Restores the store from the export in [folder], for when the data key is lost ([TillrollData.Opened.KeyLost],
 * ADR 0120). Reads the whole folder first and erases nothing if it holds no export; otherwise erases the old store
 * (unreadable without its key), opens a new one and imports. The folder is only read. Call it with no
 * [TillrollData] open, after the user has confirmed: the old database is gone afterwards.
 */
suspend fun restore(
    context: Context,
    folder: BackupFolder,
    name: String = TillrollData.DB_NAME,
): Restored {
    val found = scan(folder)
    if (found.isEmpty) return Restored.NothingToRestore(found.problems)
    TillrollData.erase(context, name)
    return when (val opened = TillrollData.open(context, name)) {
        is TillrollData.Opened.Ready -> {
            val report =
                try {
                    Backup(opened.data).import(folder, found)
                } catch (e: Throwable) {
                    opened.data.close()
                    throw e
                }
            Restored.Done(opened.data, report)
        }

        is TillrollData.Opened.KeyLost -> {
            Restored.Failed(opened.reason)
        }

        is TillrollData.Opened.Unavailable -> {
            Restored.Failed(opened.reason)
        }
    }
}
