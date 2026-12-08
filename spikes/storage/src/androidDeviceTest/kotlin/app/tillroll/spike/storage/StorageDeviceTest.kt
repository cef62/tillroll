package app.tillroll.spike.storage

import android.content.Context
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.time.measureTimedValue

const val TAG = "Spike1C"

val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

val CANDIDATES = listOf("room3", "sqldelight")

fun open(
    name: String,
    key: DataKey,
): ReceiptStore =
    when (name) {
        "room3" -> RoomStore(context, dbFile(context, "spike-room3.db"), key)
        else -> SqlDelightStore(context, dbFile(context, "spike-sqldelight.db"), key)
    }

fun candidates(key: DataKey) = CANDIDATES.map { open(it, key) }

fun deleteDatabases() = CANDIDATES.forEach { context.deleteDatabase("spike-$it.db") }

fun vault(
    key: DataKey,
    name: String = "images",
) = ImageVault(File(context.noBackupFilesDir, name).apply { mkdirs() }, key.imageKey)

/** Reads a store and its images back as [Imported], for [diff]. */
suspend fun ReceiptStore.snapshot(vault: ImageVault) =
    all().map { Imported(it, if (it.hasImage) vault.get(it.id) else null) }

@RunWith(AndroidJUnit4::class)
class StorageDeviceTest {
    private val set = syntheticReceipts(500)

    @Test
    fun bothCandidatesAreEncryptedAtRestAndReopen(): Unit =
        runBlocking {
            deleteDatabases()
            val key = DataKey.loadOrCreate(context)
            for (store in candidates(key)) {
                val (_, insert) = measureTimedValue { store.insertAll(set.map { it.receipt }) }
                store.close()
                val file = dbFile(context, "spike-${store.name}.db")
                val header = file.readBytes().copyOf(16)
                assertFalse(
                    header.contentEquals("SQLite format 3\u0000".encodeToByteArray()),
                    "${store.name} is plaintext",
                )
                // Neither stock SQLite nor SQLCipher with another key can read it. Work on a copy with no-op error
                // handlers: the framework's default handler deletes a file it cannot read as "corrupt".
                val copy = File(context.cacheDir, "copy.db").also { file.copyTo(it, overwrite = true) }
                assertFails {
                    android.database.sqlite.SQLiteDatabase
                        .openDatabase(copy.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY) { }
                        .rawQuery("SELECT count(*) FROM receipt", null)
                        .use { it.moveToFirst() }
                }
                assertFails {
                    net.zetetic.database.sqlcipher.SQLiteDatabase
                        .openDatabase(copy.path, "wrong".encodeToByteArray(), null, 0, { _, _ -> }, null)
                        .rawQuery("SELECT count(*) FROM receipt", null)
                        .use { it.moveToFirst() }
                }
                val again = open(store.name, key)
                val (rows, read) = measureTimedValue { again.all() }
                again.close()
                assertEquals(set.map { it.receipt }.sortedBy { it.id }, rows)
                Log.i(
                    TAG,
                    "${store.name}: insert 500 in $insert, reopen+read 500 in $read, file ${file.length()} bytes",
                )
            }
            Log.i(TAG, "wrapping key in StrongBox: ${key.strongBox}")
        }

    /** Timings for ADR 0040: five rounds, alternating which library goes first, after a warm-up of both. */
    @Test
    fun benchmarkInBothOrders(): Unit =
        runBlocking {
            val key = DataKey.loadOrCreate(context)
            loadSqlCipher()
            val rows = set.map { it.receipt }
            val times = CANDIDATES.associateWith { mutableListOf<Pair<Long, Long>>() }
            for (round in 0..5) {
                for (name in if (round % 2 == 0) CANDIDATES else CANDIDATES.reversed()) {
                    context.deleteDatabase("spike-$name.db")
                    val (_, insert) = open(name, key).use { s -> measureTimedValue { s.insertAll(rows) } }
                    val (_, read) = open(name, key).use { s -> measureTimedValue { s.all() } }
                    if (round > 0) times.getValue(name) += insert.inWholeMilliseconds to read.inWholeMilliseconds
                }
            }
            for ((name, t) in times) {
                Log.i(
                    TAG,
                    "bench $name: insert 500 median ${t.map { it.first }.sorted()[2]} ms ${t.map { it.first }}, " +
                        "open+read 500 median ${t.map { it.second }.sorted()[2]} ms ${t.map { it.second }}",
                )
            }
        }

    @Test
    fun imagesAreEncryptedAndBoundToTheirId() {
        val key = DataKey.loadOrCreate(context)
        val v = vault(key, "images-test")
        val plain = set.first { it.image != null }
        val image = checkNotNull(plain.image)
        v.put(plain.receipt.id, image)
        val onDisk = v.file(plain.receipt.id).readBytes()
        assertFalse(onDisk.copyOfRange(12, 44).contentEquals(image.copyOfRange(0, 32)), "image stored in clear")
        assertContentEquals(image, v.get(plain.receipt.id))
        // A file copied under another id fails authentication instead of showing the wrong picture.
        v.file("swapped").writeBytes(onDisk)
        assertFails { v.get("swapped") }
    }

    @Test
    fun fiveHundredReceiptsExportAndReimportThroughDocumentFileWithZeroDifferences(): Unit =
        runBlocking {
            deleteDatabases()
            val key = DataKey.loadOrCreate(context)
            val room = open("room3", key)
            val sqlDelight = open("sqldelight", key)
            val source =
                vault(key, "images-a").also { v ->
                    set.forEach {
                        if (it.image !=
                            null
                        ) {
                            v.put(it.receipt.id, it.image)
                        }
                    }
                }
            room.insertAll(set.map { it.receipt })

            val dir = File(context.cacheDir, "export").apply { deleteRecursively() }.apply { mkdirs() }
            val tree = DocumentTree(context, DocumentFile.fromFile(dir))
            val (_, exportTime) = measureTimedValue { export(room.all(), { source.get(it.id) }, tree) }

            // Re-import into the other library and a separate image folder, then compare with the generator.
            val target = vault(key, "images-b")
            val (_, importTime) =
                measureTimedValue {
                    val imported = import(tree)
                    sqlDelight.insertAll(imported.map { it.receipt })
                    imported.forEach { if (it.image != null) target.put(it.receipt.id, it.image) }
                }
            assertEquals(emptyList(), diff(set, sqlDelight.snapshot(target)))
            assertEquals(emptyList(), diff(set, room.snapshot(source)))
            val files = dir.walkTopDown().filter { it.isFile }.toList()
            assertEquals(500 + set.count { it.image != null }, files.size)
            Log.i(TAG, "export 500 in $exportTime, import 500 in $importTime, ${files.size} files")
            room.close()
            sqlDelight.close()
        }
}
