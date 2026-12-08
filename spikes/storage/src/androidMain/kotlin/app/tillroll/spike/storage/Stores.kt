package app.tillroll.spike.storage

import android.content.Context
import androidx.room3.Room
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import app.tillroll.spike.storage.sqldelight.SqlDelightDb
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver
import java.io.File

/** The two candidates behind one face, so the device tests run the same checks on both. */
interface ReceiptStore : AutoCloseable {
    val name: String

    suspend fun insertAll(receipts: List<Receipt>)

    suspend fun all(): List<Receipt>
}

private var sqlcipherLoaded = false

/** SQLCipher's native library must be loaded once per process before any database call. */
@Synchronized
fun loadSqlCipher() {
    if (!sqlcipherLoaded) System.loadLibrary("sqlcipher")
    sqlcipherLoaded = true
}

fun dbFile(
    context: Context,
    name: String,
): File = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }

/** Room 3 on SQLCipher through SQLCipher's own androidx.sqlite driver (the KMP driver API, no SupportSQLite). */
class RoomStore(
    context: Context,
    file: File,
    key: DataKey,
) : ReceiptStore {
    override val name = "room3"
    private val db: SpikeRoomDb

    init {
        loadSqlCipher()
        db =
            Room
                .databaseBuilder<SpikeRoomDb>(context.applicationContext, file.absolutePath)
                .setDriver(SQLCipherDriver(key.dbPassphrase, null, null))
                .build()
    }

    override suspend fun insertAll(receipts: List<Receipt>) = db.receipts().insertAll(receipts)

    override suspend fun all() = db.receipts().all()

    override fun close() = db.close()
}

/** SQLDelight on SQLCipher through the SupportSQLite factory, the path SQLDelight's Android driver takes. */
class SqlDelightStore(
    context: Context,
    file: File,
    key: DataKey,
) : ReceiptStore {
    override val name = "sqldelight"
    private val driver: AndroidSqliteDriver
    private val db: SqlDelightDb

    init {
        loadSqlCipher()
        driver =
            AndroidSqliteDriver(
                schema = SqlDelightDb.Schema,
                context = context.applicationContext,
                name = file.absolutePath,
                factory = SupportOpenHelperFactory(key.dbPassphrase),
            )
        db = SqlDelightDb(driver)
    }

    override suspend fun insertAll(receipts: List<Receipt>) =
        db.receiptQueries.transaction {
            receipts.forEach {
                db.receiptQueries.insert(
                    app.tillroll.spike.storage.sqldelight.Receipt(
                        it.id,
                        it.date,
                        it.shop,
                        it.totalMinor,
                        it.currency,
                        it.kind,
                        it.payment,
                        it.category,
                        it.note,
                        if (it.hasImage) 1L else 0L,
                        it.createdAtMillis,
                    ),
                )
            }
        }

    override suspend fun all() =
        db.receiptQueries.all().executeAsList().map {
            Receipt(
                it.id,
                it.date,
                it.shop,
                it.totalMinor,
                it.currency,
                it.kind,
                it.payment,
                it.category,
                it.note,
                it.hasImage != 0L,
                it.createdAtMillis,
            )
        }

    override fun close() = driver.close()
}
