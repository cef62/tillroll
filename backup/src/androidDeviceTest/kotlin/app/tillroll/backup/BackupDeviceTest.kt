package app.tillroll.backup

import android.content.Context
import android.provider.DocumentsContract
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.tillroll.data.TillrollData
import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountId
import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetId
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Reimbursement
import app.tillroll.shared.domain.ReimbursementStatus
import app.tillroll.shared.domain.Source
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.time.measureTimedValue

private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

private fun sha256(bytes: ByteArray) =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
        "%02x".format(it)
    }

/** Everything the store holds, attachment bytes as their SHA-256 (read through the store, decrypted). */
private data class Snapshot(
    val expenses: List<Expense>,
    val categories: List<Category>,
    val accounts: List<Account>,
    val budgets: List<Budget>,
    val attachments: List<Pair<Attachment, String>>,
)

private suspend fun TillrollData.snapshot(): Snapshot {
    val expenses = expenses.all().sortedBy { it.id.value }
    return Snapshot(
        expenses,
        categories.observeAll().first().sortedBy { it.id.value },
        accounts.observeAll().first().sortedBy { it.id.value },
        budgets.observeAll().first().sortedBy { it.id.value },
        expenses.flatMap { e ->
            attachments.list(e.id).sortedBy { it.id.value }.map { it to sha256(checkNotNull(attachments.read(it.id))) }
        },
    )
}

/** Step 2E gate on the real encrypted store and a documents provider: round trip with zero differences, 500 in 30 s. */
@RunWith(AndroidJUnit4::class)
class BackupDeviceTest {
    private val name = "backup-${System.nanoTime()}.db"
    private val tree = "tree-${System.nanoTime()}"
    private val rome = TimeZone.of("Europe/Rome")
    private val newYork = TimeZone.of("America/New_York")
    private val t0 = Instant.parse("2026-12-16T10:00:00.123Z")

    private fun folder(dir: String = tree): TreeFolder {
        File(context.filesDir, "saf/$dir").mkdirs()
        return TreeFolder(
            context.contentResolver,
            DocumentsContract.buildTreeDocumentUri(TestDocumentsProvider.AUTHORITY, dir),
        )
    }

    private suspend fun open() = assertIs<TillrollData.Opened.Ready>(TillrollData.open(context, name)).data

    @After
    fun cleanUp(): Unit =
        runBlocking {
            TillrollData.erase(context, name)
            File(context.filesDir, "saf").deleteRecursively()
        }

    private fun expense(i: Int) =
        Expense(
            id = ExpenseId("exp-$i"),
            amount = Money(100L + i, if (i % 2 == 0) Currency.EUR else Currency.USD),
            converted = if (i % 5 == 0) Money(90L + i, if (i % 2 == 0) Currency.USD else Currency.EUR) else null,
            occurrence =
                if (i % 3 == 0) {
                    Occurrence.of(t0 - (i * 24).hours, rome)
                } else {
                    Occurrence.of(Instant.parse("2027-01-01T02:05:00Z") - (i * 30).hours, newYork)
                },
            merchant = "Shop \"$i\" ☕ — à la carte",
            categoryId = if (i % 4 == 0) CategoryId("cat-food") else null,
            accountId = AccountId("acc-card"),
            source = if (i % 3 == 0) Source.GOOGLE_PAY else Source.SCAN,
            sourceRef = if (i % 3 == 0) "wallet:key-$i:${1798759800000 + i}" else null,
            status = if (i % 7 == 0) ExpenseStatus.DRAFT else ExpenseStatus.CONFIRMED,
            note = if (i % 2 == 0) "line one\r\nline two {\"json\": true}" else "",
            reimbursement = if (i % 6 == 0) Reimbursement(ReimbursementStatus.CLAIMED, null) else null,
            returnBy = if (i % 8 == 0) LocalDate(2027, 1, 14) else null,
            warrantyUntil = if (i % 9 == 0) LocalDate(2028, 12, 31) else null,
            createdAt = t0,
            updatedAt = t0 + i.hours,
        )

    private suspend fun TillrollData.add(
        expense: Int,
        n: Int,
        bytes: ByteArray,
        mime: String,
    ) = attachments.add(
        Attachment(
            AttachmentId("att-$expense-$n"),
            ExpenseId("exp-$expense"),
            if (mime == "application/pdf") AttachmentKind.INVOICE else AttachmentKind.RECEIPT,
            mime,
            bytes.size.toLong(),
            sha256(bytes),
            t0,
        ),
        bytes,
    )

    @Test
    fun fiveHundredReceiptsExportEraseRestoreWithZeroDifferences(): Unit =
        runBlocking {
            val data = open()
            val random = Random(2026)
            data.categories.upsert(Category(CategoryId("cat-food"), "Spesa & casa", 0xFF4CAF50, false))
            data.categories.upsert(Category(CategoryId("cat-old"), "Old \"quoted\"\n", null, true))
            data.accounts.upsert(
                Account(AccountId("acc-card"), "Visa", AccountKind.CARD, Currency.EUR, "Visa •• 1234", false),
            )
            data.budgets.upsert(Budget(BudgetId("bud-eur"), CategoryId("cat-food"), Money(40000, Currency.EUR)))
            data.budgets.upsert(Budget(BudgetId("bud-usd"), null, Money(150000, Currency.USD)))
            // 500 receipts: a 200 KB photo each (a scanned receipt JPEG), a 50 KB PDF on every fourth, and every tenth
            // a Google Pay payment with no file.
            for (i in 1..500) {
                data.expenses.upsert(expense(i))
                if (i % 10 != 0) data.add(i, 1, random.nextBytes(200 * 1024), "image/jpeg")
                if (i % 4 == 1) data.add(i, 2, random.nextBytes(50 * 1024), "application/pdf")
            }
            val before = data.snapshot()
            assertEquals(500, before.expenses.size)
            assertEquals(450 + 125, before.attachments.size)

            val (exported, exportTime) = measureTimedValue { Backup(data).export(folder()) }
            data.close()
            assertEquals(ExportReport(500, 575, 0, 0, emptyList()), exported)

            val (restored, restoreTime) = measureTimedValue { restore(context, folder(), name) }
            assertIs<Restored.Done>(restored)
            assertTrue(!restorePending(context))
            val report = restored.report
            assertEquals(emptyList(), report.problems)
            assertEquals(500, report.expensesAdded)
            assertEquals(575, report.attachmentsAdded)
            val after = restored.data.snapshot()

            // The regular case: export again into the folder that holds the export (reads all 500 JSON files first).
            val (reExported, reExportTime) = measureTimedValue { Backup(restored.data).export(folder()) }
            assertEquals(ExportReport(500, 0, 575, 0, emptyList()), reExported)

            // Re-exporting the restored store into a fresh folder gives the same files, byte for byte.
            val again = folder("$tree-again")
            Backup(restored.data).export(again)
            restored.data.close()
            val first = folder().list()
            assertEquals(first, again.list())
            for (path in first.keys.filter {
                it.endsWith(".json")
            }) {
                assertContentEquals(folder().read(path), again.read(path), path)
            }

            Log.i(
                "BackupPerf",
                "500 receipts, 575 files (~107 MB): export ${exportTime.inWholeMilliseconds} ms, " +
                    "erase + restore ${restoreTime.inWholeMilliseconds} ms, " +
                    "export again into it ${reExportTime.inWholeMilliseconds} ms",
            )
            assertEquals(before, after)
            assertTrue(exportTime.inWholeSeconds < 30, "export took $exportTime")
            assertTrue(restoreTime.inWholeSeconds < 30, "restore took $restoreTime")
            assertTrue(reExportTime.inWholeSeconds < 30, "re-export took $reExportTime")
        }

    @Test
    fun restoreFromAFolderWithNoExportErasesNothing(): Unit =
        runBlocking {
            val data = open()
            data.expenses.upsert(expense(1))
            data.close()
            val f = folder()
            f.write("notes.txt", "not an export".encodeToByteArray())
            f.write("2026/12/broken.json", "{".encodeToByteArray())
            val result = restore(context, folder(), name)
            assertIs<Restored.NothingToRestore>(result)
            assertTrue(!restorePending(context))
            assertEquals(listOf("2026/12/broken.json"), result.problems.map { it.path })
            val reopened = open()
            assertEquals(listOf(expense(1)), reopened.expenses.all())
            reopened.close()
        }

    @Test
    fun treeFolderKeepsExactNamesTruncatesAndListsOnlyTheLayout(): Unit =
        runBlocking {
            val f = folder()
            f.write("2026/12/a.json", "long content".encodeToByteArray())
            f.write("2026/12/a.b.jpg", byteArrayOf(1, 2, 3))
            f.write("categories.json", "{}".encodeToByteArray())
            f.write("photos/x.jpg", byteArrayOf(9))
            f.write("2026/notes/y.json", byteArrayOf(9))
            // The provider appended extensions on create; TreeFolder renamed them back.
            assertTrue(File(context.filesDir, "saf/$tree/2026/12/a.json").exists())
            assertTrue(File(context.filesDir, "saf/$tree/2026/12/a.b.jpg").exists())

            // A new instance lists from the provider, not from its own cache.
            val fresh = folder()
            assertEquals(mapOf("2026/12/a.json" to 12L, "2026/12/a.b.jpg" to 3L, "categories.json" to 2L), fresh.list())
            fresh.write("2026/12/a.json", "short".encodeToByteArray())
            assertEquals("short", folder().read("2026/12/a.json")?.decodeToString())
            assertNull(fresh.read("2026/12/missing.json"))
            fresh.delete("2026/12/a.b.jpg")
            fresh.delete("2026")
            assertEquals(setOf("2026/12/a.json", "categories.json"), folder().list().keys)
        }
}
