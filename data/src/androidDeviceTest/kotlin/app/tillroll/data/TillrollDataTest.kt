package app.tillroll.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import app.tillroll.shared.domain.Currency.EUR
import app.tillroll.shared.domain.Currency.USD
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Reimbursement
import app.tillroll.shared.domain.ReimbursementStatus
import app.tillroll.shared.domain.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

/** Repositories on the real encrypted store (ADR 0052). Each test gets a fresh database file. */
@RunWith(AndroidJUnit4::class)
class TillrollDataTest {
    private val name = "test-${System.nanoTime()}.db"
    private lateinit var data: TillrollData

    private val rome = TimeZone.of("Europe/Rome")
    private val t0 = Instant.parse("2026-12-16T10:00:00.123Z")

    private fun expense(
        id: String,
        amount: Money = Money(3350, EUR),
        occurrence: Occurrence = Occurrence.of(t0, rome),
        source: Source = Source.MANUAL,
        sourceRef: String? = null,
        status: ExpenseStatus = ExpenseStatus.CONFIRMED,
    ) = Expense(
        id = ExpenseId(id),
        amount = amount,
        converted = null,
        occurrence = occurrence,
        merchant = "Bar \"Centrale\" ☕",
        categoryId = null,
        accountId = null,
        source = source,
        sourceRef = sourceRef,
        status = status,
        note = "",
        reimbursement = null,
        returnBy = null,
        warrantyUntil = null,
        createdAt = t0,
        updatedAt = t0,
    )

    private val bytes = ByteArray(40_000) { (it * 31).toByte() }

    private fun attachment(
        id: String,
        expense: String,
        content: ByteArray = bytes,
    ) = Attachment(
        AttachmentId(id),
        ExpenseId(expense),
        AttachmentKind.RECEIPT,
        "image/jpeg",
        content.size.toLong(),
        sha256(content),
        t0,
    )

    private suspend fun open(): TillrollData =
        assertIs<TillrollData.Opened.Ready>(TillrollData.open(context, name)).data

    @Before
    fun setUp(): Unit = runBlocking { data = open() }

    @After
    fun tearDown() {
        data.close()
        context.deleteDatabase(name)
        File(context.noBackupFilesDir, "attachments").deleteRecursively()
    }

    @Test
    fun everyEntityRoundTripsThroughTheDatabaseAndAReopen(): Unit =
        runBlocking {
            val category = Category(CategoryId("cat-1"), "Spesa", 0xFF4CAF50, false)
            val account = Account(AccountId("acc-1"), "Visa", AccountKind.CARD, EUR, "Visa •• 1234", false)
            val full =
                expense("exp-full", Money.parse("1741.47", USD)).copy(
                    converted = Money.parse("1656.83", EUR),
                    occurrence =
                        Occurrence.of(
                            LocalDate(2026, 12, 31),
                            LocalTime(21, 5),
                            TimeZone.of("America/New_York"),
                        ),
                    categoryId = category.id,
                    accountId = account.id,
                    note = "line\nbreak",
                    reimbursement = Reimbursement(ReimbursementStatus.CLAIMED, Money(100, EUR)),
                    returnBy = LocalDate(2027, 1, 14),
                    warrantyUntil = LocalDate(2028, 12, 31),
                    updatedAt = t0 + 5.minutes,
                )
            val noTime = expense("exp-notime", occurrence = Occurrence.of(LocalDate(2024, 2, 29), null, rome))
            val budget = Budget(BudgetId("bud-1"), null, Money(Money.MAX_MINOR, USD))
            data.categories.upsert(category)
            data.accounts.upsert(account)
            data.expenses.upsert(full)
            data.expenses.upsert(noTime)
            data.budgets.upsert(budget)
            data.attachments.add(attachment("att-1", "exp-full"), bytes)

            data.close()
            data = open()
            assertEquals(full, data.expenses.get(full.id))
            assertEquals(noTime, data.expenses.get(noTime.id))
            assertEquals(category, data.categories.get(category.id))
            assertEquals(listOf(category), data.categories.observeAll().first())
            assertEquals(account, data.accounts.get(account.id))
            assertEquals(account, data.accounts.findByWalletLabel("Visa •• 1234"))
            assertEquals(listOf(budget), data.budgets.observeAll().first())
            assertEquals(listOf(attachment("att-1", "exp-full")), data.attachments.list(full.id))
            assertContentEquals(bytes, data.attachments.read(AttachmentId("att-1")))
        }

    @Test
    fun updatingAnExpenseKeepsItsAttachments(): Unit =
        runBlocking {
            data.expenses.upsert(expense("exp-1"))
            data.attachments.add(attachment("att-1", "exp-1"), bytes)
            val edited =
                expense("exp-1", Money(3400, EUR)).copy(
                    status = ExpenseStatus.CONFIRMED,
                    updatedAt =
                        t0 + 1.minutes,
                )
            data.expenses.upsert(edited)
            assertEquals(edited, data.expenses.get(edited.id))
            assertEquals(1, data.attachments.list(edited.id).size)
            assertContentEquals(bytes, data.attachments.read(AttachmentId("att-1")))
        }

    @Test
    fun aSecondCopyOfTheSameWalletNotificationFails(): Unit =
        runBlocking {
            val ref = "wallet:key-1:1798759800000"
            val first = expense("exp-1", source = Source.GOOGLE_PAY, sourceRef = ref, status = ExpenseStatus.DRAFT)
            data.expenses.upsert(first)
            assertFails { data.expenses.upsert(first.copy(id = ExpenseId("exp-2"))) }
            assertNull(data.expenses.get(ExpenseId("exp-2")))
            assertEquals(first, data.expenses.findBySourceRef(Source.GOOGLE_PAY, ref))
            assertNull(data.expenses.findBySourceRef(Source.SCAN, ref))
            assertEquals(listOf(first), data.expenses.observeDrafts().first())
            // The same ref from another source is a different key.
            data.expenses.upsert(first.copy(id = ExpenseId("exp-3"), source = Source.SCAN))
        }

    @Test
    fun monthsFollowTheLocalDateAtThePlaceOfPurchase(): Unit =
        runBlocking {
            // 21:00 in Los Angeles on 31 Dec is already 1 Jan in Rome and in UTC; 00:30 on 1 Jan in Rome is 31 Dec UTC.
            val la =
                expense(
                    "exp-la",
                    occurrence =
                        Occurrence.of(
                            LocalDate(2026, 12, 31),
                            LocalTime(21, 0),
                            TimeZone.of("America/Los_Angeles"),
                        ),
                )
            val rome = expense("exp-rome", occurrence = Occurrence.of(Instant.parse("2026-12-31T23:30:00Z"), rome))
            data.expenses.upsert(la)
            data.expenses.upsert(rome)
            assertEquals(listOf(la), data.expenses.observeMonth(YearMonth(2026, 12)).first())
            assertEquals(listOf(rome), data.expenses.observeMonth(YearMonth(2027, 1)).first())
            assertEquals(emptyList(), data.expenses.observeMonth(YearMonth(2026, 11)).first())
        }

    @Test
    fun findNearMatchesExactAmountAndCurrencyWithinTheWindow(): Unit =
        runBlocking {
            val pay = expense("exp-pay", Money(1250, EUR), Occurrence.of(t0, rome), Source.GOOGLE_PAY, "wallet:k:1")
            data.expenses.upsert(pay)
            data.expenses.upsert(expense("exp-usd", Money(1250, USD), Occurrence.of(t0, rome)))
            data.expenses.upsert(expense("exp-other", Money(1251, EUR), Occurrence.of(t0, rome)))
            data.expenses.upsert(expense("exp-late", Money(1250, EUR), Occurrence.of(t0 + 11.minutes, rome)))
            data.expenses.upsert(
                expense("exp-notime", Money(1250, EUR), Occurrence.of(LocalDate(2026, 12, 16), null, rome)),
            )
            assertEquals(listOf(pay), data.expenses.findNear(Money(1250, EUR), t0 - 1.minutes, 10.minutes))
        }

    @Test
    fun deletingAnExpenseDeletesItsAttachmentRowsAndFiles(): Unit =
        runBlocking {
            data.expenses.upsert(expense("exp-1"))
            data.attachments.add(attachment("att-1", "exp-1"), bytes)
            val file = File(context.noBackupFilesDir, "attachments/att-1.bin")
            assertTrue(file.exists())
            data.expenses.delete(ExpenseId("exp-1"))
            assertNull(data.expenses.get(ExpenseId("exp-1")))
            assertEquals(emptyList(), data.attachments.list(ExpenseId("exp-1")))
            assertNull(data.attachments.read(AttachmentId("att-1")))
            assertFalse(file.exists())
        }

    @Test
    fun attachmentsAreCheckedAndEncrypted(): Unit =
        runBlocking {
            data.expenses.upsert(expense("exp-1"))
            // Wrong hash, wrong size, missing expense: nothing is stored.
            assertFails { data.attachments.add(attachment("att-bad", "exp-1"), bytes.copyOf().also { it[0]++ }) }
            assertFails { data.attachments.add(attachment("att-bad", "exp-1"), bytes.copyOf(10)) }
            assertFails { data.attachments.add(attachment("att-bad", "exp-missing"), bytes) }
            assertFalse(File(context.noBackupFilesDir, "attachments/att-bad.bin").exists())
            assertNull(data.attachments.read(AttachmentId("att-bad")))

            val plain = "INSURANCE POLICY 12345 — plain text marker".encodeToByteArray()
            data.attachments.add(attachment("att-1", "exp-1", plain), plain)
            val file = File(context.noBackupFilesDir, "attachments/att-1.bin")
            assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("INSURANCE"))
            // A tampered file fails to read instead of returning wrong bytes.
            file.writeBytes(file.readBytes().also { it[it.size - 1]++ })
            assertFails { data.attachments.read(AttachmentId("att-1")) }
        }

    @Test
    fun addingAnExistingAttachmentAgainFailsAndKeepsTheFirst(): Unit =
        runBlocking {
            // Review round 1, C1: the failed second add used to delete the first attachment's file.
            data.expenses.upsert(expense("exp-1"))
            data.attachments.add(attachment("att-1", "exp-1"), bytes)
            assertFails { data.attachments.add(attachment("att-1", "exp-1"), bytes) }
            assertContentEquals(bytes, data.attachments.read(AttachmentId("att-1")))
        }

    @Test
    fun concurrentAddsOfOneAttachmentLeaveExactlyOneReadableCopy(): Unit =
        runBlocking {
            // Copilot review: without the shared lock, a losing add could delete the winner's file.
            data.expenses.upsert(expense("exp-1"))
            val results =
                (1..20)
                    .map {
                        async(
                            Dispatchers.IO,
                        ) { runCatching { data.attachments.add(attachment("att-1", "exp-1"), bytes) } }
                    }.awaitAll()
            assertEquals(1, results.count { it.isSuccess })
            assertContentEquals(bytes, data.attachments.read(AttachmentId("att-1")))
        }

    @Test
    fun allAndReminderQueriesCoverEveryMonth(): Unit =
        runBlocking {
            // Review round 1, M1: export and reminders need more than one month at a time.
            val old = expense("exp-old", occurrence = Occurrence.of(LocalDate(2024, 2, 29), null, rome))
            val warranty = expense("exp-w").copy(warrantyUntil = LocalDate(2028, 12, 31))
            val returnBy = expense("exp-r").copy(returnBy = LocalDate(2027, 1, 14))
            val expired = expense("exp-x").copy(returnBy = LocalDate(2026, 1, 1))
            listOf(old, warranty, returnBy, expired).forEach { data.expenses.upsert(it) }
            assertEquals(setOf(old, warranty, returnBy, expired), data.expenses.all().toSet())
            assertEquals(setOf(warranty, returnBy), data.expenses.withReminderFrom(LocalDate(2027, 1, 14)).toSet())
            assertEquals(setOf(warranty), data.expenses.withReminderFrom(LocalDate(2027, 1, 15)).toSet())
        }

    @Test
    fun oneBudgetPerCategoryAndCurrency(): Unit =
        runBlocking {
            val overall = Budget(BudgetId("bud-1"), null, Money(500_00, EUR))
            data.budgets.upsert(overall)
            assertFails { data.budgets.upsert(overall.copy(id = BudgetId("bud-2"))) }
            data.budgets.upsert(overall.copy(id = BudgetId("bud-3"), monthlyLimit = Money(300_00, USD)))
            data.budgets.upsert(overall.copy(id = BudgetId("bud-4"), categoryId = CategoryId("cat-1")))
            data.budgets.upsert(overall.copy(monthlyLimit = Money(600_00, EUR)))
            data.budgets.delete(BudgetId("bud-3"))
            assertEquals(
                setOf(
                    overall.copy(monthlyLimit = Money(600_00, EUR)),
                    overall.copy(id = BudgetId("bud-4"), categoryId = CategoryId("cat-1")),
                ),
                data.budgets
                    .observeAll()
                    .first()
                    .toSet(),
            )
        }

    @Test
    fun theDatabaseFileIsEncrypted(): Unit =
        runBlocking {
            data.expenses.upsert(expense("exp-1"))
            data.close()
            val header = context.getDatabasePath(name).readBytes().copyOf(16)
            assertFalse(header.contentEquals("SQLite format 3\u0000".encodeToByteArray()), "plaintext database")
            data = open()
        }

    @Test
    fun aCopiedDatabaseFileCannotBeOpened(): Unit =
        runBlocking {
            // Step 2D gate: someone who copies tillroll.db off the phone gets nothing without this phone's Keystore.
            data.expenses.upsert(expense("exp-1"))
            data.close()
            val copy = File(context.cacheDir, "copied-$name")
            context.getDatabasePath(name).copyTo(copy, overwrite = true)
            try {
                // Plain SQLite, as the sqlite3 tool on a computer: refused. A no-op error handler, because the
                // default one deletes a file it reads as corrupt (ADR 0040).
                assertFails {
                    SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READONLY) {}.use { db ->
                        db.rawQuery("SELECT count(*) FROM sqlite_master", null).use { it.moveToFirst() }
                    }
                }
                // SQLCipher with any other key, as on another phone with another Keystore key: refused.
                val otherKey = ("x'" + "00".repeat(32) + "'").encodeToByteArray()
                assertFails {
                    val connection = SQLCipherDriver(otherKey, null, null).open(copy.path)
                    try {
                        val statement = connection.prepare("SELECT count(*) FROM sqlite_master")
                        try {
                            statement.step()
                        } finally {
                            statement.close()
                        }
                    } finally {
                        connection.close()
                    }
                }
                assertTrue(copy.exists(), "probing must not delete the file")
            } finally {
                copy.delete()
            }
            data = open()
        }

    @Test
    fun aLostKeyIsReportedAndTheDatabaseIsLeftUntouched(): Unit =
        runBlocking {
            data.expenses.upsert(expense("exp-1"))
            data.close()
            val file = context.getDatabasePath(name)
            val before = file.readBytes()
            DataKey.destroy(context)
            assertIs<TillrollData.Opened.KeyLost>(TillrollData.open(context, name))
            assertContentEquals(before, file.readBytes())
            // Still refused while the database exists: a new key is never made over it.
            assertIs<TillrollData.Opened.KeyLost>(TillrollData.open(context, name))
            context.deleteDatabase(name)
            data = open() // a fresh install makes a new key
        }

    @Test
    fun aCorruptKeyBlobIsReportedNotThrown(): Unit =
        runBlocking {
            // Review round 1, M2: an unwrap failure crashed open() on every start.
            data.close()
            val blob = File(context.noBackupFilesDir, "datakey-v1.bin")
            blob.appendBytes(byteArrayOf(1))
            assertIs<TillrollData.Opened.KeyLost>(TillrollData.open(context, name))
            // With no database there is nothing to lose: a new key replaces the broken one.
            context.deleteDatabase(name)
            data = open()
            data.expenses.upsert(expense("exp-1"))
        }
}
