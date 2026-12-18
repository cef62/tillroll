package app.tillroll.data

import android.content.Context
import androidx.room3.Room
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.BudgetRepository
import app.tillroll.shared.domain.CategoryRepository
import app.tillroll.shared.domain.ExpenseRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** The encrypted store (ADR 0040, 0052): one per process, opened with [open]. */
class TillrollData private constructor(
    private val db: TillrollDb,
    vault: AttachmentVault,
) : AutoCloseable {
    val expenses: ExpenseRepository = RoomExpenseRepository(db, vault, files)
    val attachments: AttachmentRepository = RoomAttachmentRepository(db, vault, files)
    val categories: CategoryRepository = RoomCategoryRepository(db)
    val accounts: AccountRepository = RoomAccountRepository(db)
    val budgets: BudgetRepository = RoomBudgetRepository(db)

    override fun close() = db.close()

    sealed interface Opened {
        class Ready(
            val data: TillrollData,
        ) : Opened

        /**
         * A database exists but its key is gone or does not open it (factory reset of the Keystore, cleared
         * `no_backup`, a vendor bug). Nothing was changed or deleted: the app must say so and offer an import from
         * the export, never start empty over the old file (ADR 0040).
         */
        class KeyLost(
            val reason: String,
        ) : Opened

        /** No database and no key can be made (Keystore failure, disk full): nothing is stored, retry later. */
        class Unavailable(
            val reason: String,
        ) : Opened
    }

    companion object {
        const val DB_NAME = "tillroll.db"

        private val opening = Mutex()

        // One lock for every change that touches attachment files and rows together, so no interleaving can leave a
        // row without its file or remove a file another call just wrote. Process-wide: all handles share one folder.
        private val files = Mutex()

        private var sqlcipherLoaded = false

        /** SQLCipher's native library must be loaded once per process before any database call. */
        @Synchronized
        private fun loadSqlCipher() {
            if (!sqlcipherLoaded) System.loadLibrary("sqlcipher")
            sqlcipherLoaded = true
        }

        private fun attachmentDir(app: Context) = File(app.noBackupFilesDir, "attachments")

        /**
         * Deletes the database [name], the data key and every attachment file, so the next [open] starts empty with
         * a new key. For a restore after [Opened.KeyLost] (ADR 0120): the old data cannot be read without its key.
         * Irreversible: the app asks the user first, and calls it only with no [TillrollData] open. The key and the
         * attachment folder are app-wide, so every database name loses them.
         */
        suspend fun erase(
            context: Context,
            name: String = DB_NAME,
        ): Unit =
            opening.withLock {
                val app = context.applicationContext
                // Deletes the file and its -wal, -shm and -journal without opening it (the framework would see "corrupt").
                app.deleteDatabase(name)
                // The key goes only once the database is gone: a database left behind with a new key reads as KeyLost.
                check(!app.getDatabasePath(name).exists()) { "cannot delete database $name" }
                DataKey.destroy(app)
                attachmentDir(app).deleteRecursively()
            }

        /** Opens the store, creating the key and the database on first run. [name] is for tests. */
        suspend fun open(
            context: Context,
            name: String = DB_NAME,
        ): Opened =
            // Serialized: a second first-run open must not replace a key the first one is creating a database with.
            opening.withLock {
                val app = context.applicationContext
                val file = app.getDatabasePath(name)
                val key =
                    try {
                        DataKey.load(app, create = !file.exists()) ?: return@withLock Opened.KeyLost("data key missing")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // The blob does not unwrap (corrupt file, Keystore bug). With a database this is a lost key;
                        // without one there is nothing to lose, so start over with a new key.
                        if (file.exists()) return@withLock Opened.KeyLost("data key unreadable: ${e.message}")
                        try {
                            DataKey.destroy(app)
                            checkNotNull(DataKey.load(app, create = true))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            return@withLock Opened.Unavailable("no data key can be made: ${e.message}")
                        }
                    }
                loadSqlCipher()
                file.parentFile?.mkdirs()
                val db =
                    Room
                        .databaseBuilder<TillrollDb>(app, file.absolutePath)
                        .setDriver(SQLCipherDriver(key.dbPassphrase, null, null))
                        .build()
                // Room opens lazily: read once now so a wrong key shows here, not in the first screen's query.
                try {
                    db.expenses().count()
                } catch (e: CancellationException) {
                    db.close()
                    throw e
                } catch (e: Exception) {
                    // SQLCipher reports a wrong key as "file is not a database"; any open failure lands here.
                    db.close()
                    return@withLock Opened.KeyLost("database does not open: ${e.message}")
                }
                val vault = AttachmentVault(attachmentDir(app).apply { mkdirs() }, key.fileKey)
                return@withLock Opened.Ready(TillrollData(db, vault))
            }
    }
}
