package app.tillroll.backup

import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountId
import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetId
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseFile
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.ExportFormat
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Reimbursement
import app.tillroll.shared.domain.ReimbursementStatus
import app.tillroll.shared.domain.Source
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

private val rome = TimeZone.of("Europe/Rome")
private val newYork = TimeZone.of("America/New_York")
private val t0 = Instant.parse("2026-12-16T10:00:00.123Z")

private fun expense(
    i: Int,
    updated: Instant = t0,
) = Expense(
    id = ExpenseId("exp-$i"),
    amount = Money(100L + i, if (i % 2 == 0) Currency.EUR else Currency.USD),
    converted = if (i % 5 == 0) Money(90L + i, if (i % 2 == 0) Currency.USD else Currency.EUR) else null,
    // Spread over months and years, with a New York evening that is already the next day in UTC.
    occurrence =
        if (i % 3 == 0) {
            Occurrence.of(t0 - (i * 24).hours, rome)
        } else {
            Occurrence.of(Instant.parse("2027-01-01T02:05:00Z") - (i * 30 * 24).hours, newYork)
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
    createdAt = minOf(t0, updated),
    updatedAt = updated,
)

private fun bytes(
    seed: Int,
    size: Int,
) = ByteArray(size) { (it * 31 + seed).toByte() }

private fun attachment(
    expense: Int,
    n: Int,
    content: ByteArray,
    mime: String = "image/jpeg",
) = Attachment(
    id = AttachmentId("att-$expense-$n"),
    expenseId = ExpenseId("exp-$expense"),
    kind = if (mime == "application/pdf") AttachmentKind.INVOICE else AttachmentKind.RECEIPT,
    mimeType = mime,
    sizeBytes = content.size.toLong(),
    sha256 = sha256(content),
    addedAt = t0,
)

/** [n] expenses: most with a photo, some with a PDF too, some (Google Pay drafts) with nothing. */
private fun store(n: Int = 30) =
    FakeStore().apply {
        runBlocking {
            categoryRepo.upsert(Category(CategoryId("cat-food"), "Spesa & casa", 0xFF4CAF50, false))
            categoryRepo.upsert(Category(CategoryId("cat-old"), "Old \"quoted\"\n", null, true))
            accountRepo.upsert(
                Account(AccountId("acc-card"), "Visa", AccountKind.CARD, Currency.EUR, "Visa •• 1234", false),
            )
            budgetRepo.upsert(Budget(BudgetId("bud-eur"), CategoryId("cat-food"), Money(40000, Currency.EUR)))
            budgetRepo.upsert(Budget(BudgetId("bud-usd"), null, Money(150000, Currency.USD)))
            for (i in 1..n) {
                expenseRepo.upsert(expense(i))
                if (i % 10 != 0) bytes(i, 2000 + i).let { attachmentRepo.add(attachment(i, 1, it), it) }
                if (i % 4 == 1) bytes(-i, 500).let { attachmentRepo.add(attachment(i, 2, it, "application/pdf"), it) }
            }
        }
    }

private fun FakeStore.assertSameAs(other: FakeStore) {
    assertEquals(other.expenses, expenses)
    assertEquals(other.categories, categories)
    assertEquals(other.accounts, accounts)
    assertEquals(other.budgets, budgets)
    assertEquals(other.attachments.mapValues { it.value.first }, attachments.mapValues { it.value.first })
    for ((id, pair) in other.attachments) assertContentEquals(pair.second, attachments.getValue(id).second, "$id")
}

private fun assertSameFiles(
    expected: MapFolder,
    actual: MapFolder,
) {
    assertEquals(expected.files.keys, actual.files.keys)
    for ((path, b) in expected.files) assertContentEquals(b, actual.files[path], path)
}

class BackupTest {
    @Test
    fun exportWipeImportHasZeroDifferences(): Unit =
        runBlocking {
            val original = store()
            val folder = MapFolder()
            val exported = original.backup.export(folder)
            assertEquals(ExportReport(30, 35, 0, 0, emptyList()), exported)
            assertTrue("2026/12/exp-3.json" in folder.files, folder.files.keys.toString())
            assertTrue("2026/12/exp-3.att-3-1.jpg" in folder.files)
            assertTrue("2026/12/exp-1.att-1-2.pdf" in folder.files)

            val restored = FakeStore()
            val report = restored.backup.import(folder)
            assertEquals(emptyList(), report.problems)
            assertEquals(30, report.expensesAdded)
            assertEquals(27 + 8, report.attachmentsAdded)
            assertEquals(Triple(2, 1, 2), Triple(report.categoriesAdded, report.accountsAdded, report.budgetsAdded))
            restored.assertSameAs(original)

            // And the restored store exports byte for byte the same folder.
            val again = MapFolder()
            restored.backup.export(again)
            assertSameFiles(folder, again)
        }

    @Test
    fun reExportRewritesNoAttachmentAndChangesNoByte(): Unit =
        runBlocking {
            val s = store()
            val folder = MapFolder()
            s.backup.export(folder)
            val before = MapFolder().apply { files.putAll(folder.files) }
            folder.writes.clear()
            assertEquals(ExportReport(30, 0, 35, 0, emptyList()), s.backup.export(folder))
            assertTrue(folder.writes.none { !it.endsWith(".json") }, folder.writes.toString())
            assertSameFiles(before, folder)
        }

    @Test
    fun truncatedAttachmentIsRewritten(): Unit =
        runBlocking {
            val s = store()
            val folder = MapFolder()
            s.backup.export(folder)
            folder.files["2026/12/exp-3.att-3-1.jpg"] = bytes(3, 10)
            assertEquals(1, s.backup.export(folder).attachmentsWritten)
            assertContentEquals(
                s.attachments.getValue(AttachmentId("att-3-1")).second,
                folder.files["2026/12/exp-3.att-3-1.jpg"],
            )
        }

    @Test
    fun movedExpenseLeavesNoOldFilesButStrangersAndRemovedAttachmentsStay(): Unit =
        runBlocking {
            val s = store()
            val folder = MapFolder()
            s.backup.export(folder)
            // Not ours, or an expense this store does not have (another export, a restore not yet imported).
            val strangers =
                listOf(
                    "notes.txt",
                    "2026/12/notes.txt",
                    "2025/01/exp-999.json",
                    "2025/01/exp-999.a.jpg",
                    "photos/x.jpg",
                )
            strangers.forEach { folder.files[it] = bytes(0, 3) }

            val e = s.expenses.getValue(ExpenseId("exp-3"))
            s.expenseRepo.upsert(
                e.copy(
                    occurrence = Occurrence(LocalDate(2026, 3, 4), null, rome),
                    updatedAt =
                        t0 + 1.hours,
                ),
            )
            s.attachmentRepo.delete(AttachmentId("att-1-2"))
            val report = s.backup.export(folder)

            assertEquals(2, report.filesDeleted)
            assertEquals(setOf("2026/12/exp-3.json", "2026/12/exp-3.att-3-1.jpg"), folder.deletes.toSet())
            assertTrue("2026/03/exp-3.json" in folder.files && "2026/03/exp-3.att-3-1.jpg" in folder.files)
            assertTrue(strangers.all { it in folder.files })
            // Review round 1, C2: an attachment the store lacks may be one an import could not add; it is carried.
            assertTrue("att-1-2" in folder.text("2026/12/exp-1.json") && "2026/12/exp-1.att-1-2.pdf" in folder.files)
        }

    @Test
    fun emptyStoreExportDeletesNothing(): Unit =
        runBlocking {
            val folder = MapFolder()
            store().backup.export(folder)
            val before =
                folder.files.keys
                    .filter { it.contains('/') }
                    .toSet()
            FakeStore().backup.export(folder)
            assertEquals(emptyList(), folder.deletes)
            assertEquals(
                before,
                folder.files.keys
                    .filter { it.contains('/') }
                    .toSet(),
            )
        }

    @Test
    fun badFilesAreReportedOneByOneAndTheRestImports(): Unit =
        runBlocking {
            val folder = MapFolder()
            store().backup.export(folder)
            val f = folder.files
            f["2026/12/exp-3.json"] = "{ not json".encodeToByteArray()
            f["2026/12/exp-6.json"] =
                folder.text("2026/12/exp-6.json").replace("\"version\": 1", "\"version\": 2").encodeToByteArray()
            f["2026/12/exp-9.json"] =
                folder.text("2026/12/exp-9.json").replace("\"note\":", "\"surprise\": 1, \"note\":").encodeToByteArray()
            val pathOf = { id: String -> f.keys.first { it.endsWith("/exp-$id.json") } }
            // Another expense's content under this name: the next export would duplicate it.
            f["2026/11/exp-12.json"] = f.getValue(pathOf("15"))
            f["2026/12/bad-utf8.json"] = byteArrayOf(0x7b, 0xff.toByte(), 0x7d)
            val p1 = pathOf("1").removeSuffix(".json")
            val p2 = pathOf("2").removeSuffix(".json")
            val p4 = pathOf("4").removeSuffix(".json")
            f.remove("$p1.att-1-1.jpg")
            f["$p2.att-2-1.jpg"] = bytes(2, 7)
            f["$p4.att-4-1.jpg"] = bytes(99, 2004)
            f["categories.json"] = folder.text("categories.json").replace("cat-old", "cat-food").encodeToByteArray()

            val restored = FakeStore()
            val report = restored.backup.import(folder)
            val bad = report.problems.map { it.path }
            assertEquals(
                setOf(
                    "2026/12/exp-3.json",
                    "2026/12/exp-6.json",
                    "2026/12/exp-9.json",
                    "2026/11/exp-12.json",
                    "2026/12/bad-utf8.json",
                    "$p1.att-1-1.jpg",
                    "$p2.att-2-1.jpg",
                    "$p4.att-4-1.jpg",
                    "categories.json",
                ),
                bad.toSet(),
                report.problems.joinToString("\n"),
            )
            assertEquals(27, report.expensesAdded)
            assertTrue(ExpenseId("exp-1") in restored.expenses && ExpenseId("exp-4") in restored.expenses)
            assertTrue(
                AttachmentId("att-1-1") !in restored.attachments && AttachmentId("att-4-1") !in restored.attachments,
            )
            assertTrue(AttachmentId("att-1-2") in restored.attachments)
            assertEquals(setOf(CategoryId("cat-food")), restored.categories.keys)
        }

    @Test
    fun twoCopiesOfAnExpenseKeepTheNewest(): Unit =
        runBlocking {
            val s = store(3)
            val folder = MapFolder()
            s.backup.export(folder)
            val e = s.expenses.getValue(ExpenseId("exp-3"))
            val moved = e.copy(occurrence = Occurrence(LocalDate(2026, 3, 4), null, rome), updatedAt = t0 + 1.hours)
            // A copied folder: the old file stays, the newer one is in another month.
            folder.files["2026/03/exp-3.json"] =
                ExportFormat.json
                    .encodeToString(
                        ExpenseFile.serializer(),
                        ExpenseFile(1, moved, emptyList()),
                    ).encodeToByteArray()
            assertTrue("2026/12/exp-3.json" in folder.files && "2026/03/exp-3.json" in folder.files)

            val restored = FakeStore()
            val report = restored.backup.import(folder)
            assertEquals(listOf(Problem("2026/12/exp-3.json", "older copy of expense exp-3: skipped")), report.problems)
            assertEquals(moved, restored.expenses[ExpenseId("exp-3")])
        }

    @Test
    fun importMergesByLastWriteAndNeverDeletes(): Unit =
        runBlocking {
            val folder = MapFolder()
            store(6).backup.export(folder)
            val local = FakeStore()
            local.categoryRepo.upsert(Category(CategoryId("cat-food"), "Renamed on the phone", null, false))
            local.budgetRepo.upsert(Budget(BudgetId("bud-other"), null, Money(1, Currency.USD)))
            local.expenseRepo.upsert(expense(1, updated = t0 + 1.hours).copy(merchant = "newer on the phone"))
            local.expenseRepo.upsert(expense(2, updated = t0 - 1.hours).copy(merchant = "older on the phone"))
            local.expenseRepo.upsert(expense(5))
            // Same Wallet notification captured again under another id.
            local.expenseRepo.upsert(expense(3).copy(id = ExpenseId("exp-dup")))
            local.expenseRepo.upsert(expense(100))

            val report = local.backup.import(folder)
            assertEquals("newer on the phone", local.expenses.getValue(ExpenseId("exp-1")).merchant)
            assertEquals(expense(2), local.expenses.getValue(ExpenseId("exp-2")))
            assertEquals(ImportReport(2, 1, 1, 1, 5, 1, 1, 1, report.problems), report)
            assertEquals(
                listOf("budgets.json", "2026/12/exp-3.json"),
                report.problems.map { it.path },
                report.problems.toString(),
            )
            assertEquals("Renamed on the phone", local.categories.getValue(CategoryId("cat-food")).name)
            assertTrue(ExpenseId("exp-100") in local.expenses && ExpenseId("exp-3") !in local.expenses)
        }

    @Test
    fun scanChangesNothing(): Unit =
        runBlocking {
            val folder = MapFolder()
            store(5).backup.export(folder)
            folder.writes.clear()
            val found = scan(folder)
            assertEquals(5, found.expenses.size)
            assertTrue(folder.writes.isEmpty() && folder.deletes.isEmpty())
            assertTrue(scan(MapFolder().apply { files["notes.txt"] = bytes(1, 1) }).isEmpty)
        }
}

/** Regression tests for review round 1 (PR 24). */
class BackupReviewTest {
    private fun exp(
        id: String,
        cat: String? = null,
        acc: String? = null,
        date: LocalDate = LocalDate(2026, 12, 16),
    ) = expense(1).copy(
        id = ExpenseId(id),
        occurrence = Occurrence(date, null, rome),
        categoryId = cat?.let(::CategoryId),
        accountId = acc?.let(::AccountId),
        sourceRef = null,
        source = Source.SCAN,
    )

    private fun att(
        e: String,
        a: String,
        b: ByteArray,
    ) = Attachment(AttachmentId(a), ExpenseId(e), AttachmentKind.RECEIPT, "image/jpeg", b.size.toLong(), sha256(b), t0)

    private fun FakeStore.backupWith(attachments: AttachmentRepository) =
        Backup(expenseRepo, attachments, categoryRepo, accountRepo, budgetRepo)

    @Test
    fun freshStoreExportKeepsTheFolderRootEntriesItLacks(): Unit =
        runBlocking {
            val old = FakeStore()
            old.categoryRepo.upsert(Category(CategoryId("cat-old"), "Groceries", null, false))
            old.accountRepo.upsert(Account(AccountId("acc-old"), "Visa", AccountKind.CARD, Currency.EUR, null, false))
            old.budgetRepo.upsert(Budget(BudgetId("bud-old"), CategoryId("cat-old"), Money(40000, Currency.EUR)))
            old.expenseRepo.upsert(exp("e-old", "cat-old", "acc-old"))
            val folder = MapFolder()
            old.backup.export(folder)

            val fresh = FakeStore()
            fresh.categoryRepo.upsert(Category(CategoryId("cat-old"), "Renamed", null, false))
            fresh.expenseRepo.upsert(exp("e-new"))
            fresh.backup.export(folder)

            val restored = FakeStore()
            assertEquals(emptyList(), restored.backup.import(folder).problems)
            assertEquals(setOf(ExpenseId("e-old"), ExpenseId("e-new")), restored.expenses.keys)
            assertEquals("Renamed", restored.categories.getValue(CategoryId("cat-old")).name)
            assertEquals(setOf(AccountId("acc-old")), restored.accounts.keys)
            assertEquals(setOf(BudgetId("bud-old")), restored.budgets.keys)
        }

    @Test
    fun exportAfterAPartialRestoreKeepsTheAttachmentItCouldNotAdd(): Unit =
        runBlocking {
            val old = FakeStore()
            old.expenseRepo.upsert(exp("e1"))
            val photo = bytes(1, 5000)
            old.attachmentRepo.add(att("e1", "a1", photo), photo)
            val folder = MapFolder()
            old.backup.export(folder)

            val restored = FakeStore()
            val diskFull =
                object : AttachmentRepository by restored.attachmentRepo {
                    override suspend fun add(
                        attachment: Attachment,
                        bytes: ByteArray,
                    ) = error("ENOSPC: No space left on device")
                }
            assertEquals(
                listOf("2026/12/e1.a1.jpg"),
                restored
                    .backupWith(diskFull)
                    .import(folder)
                    .problems
                    .map { it.path },
            )
            restored.backup.export(folder)
            // Then the expense moves month: the photo moves with it.
            restored.expenseRepo.upsert(exp("e1", date = LocalDate(2026, 11, 2)).copy(updatedAt = t0 + 1.hours))
            restored.backup.export(folder)
            assertEquals(
                setOf("2026/11/e1.json", "2026/11/e1.a1.jpg"),
                folder.files.keys
                    .filter { it.contains('/') }
                    .toSet(),
            )

            val again = FakeStore()
            assertEquals(emptyList(), again.backup.import(folder).problems)
            assertContentEquals(photo, again.attachments.getValue(AttachmentId("a1")).second)
        }

    @Test
    fun oneUnreadableAttachmentLeavesOnlyItsExpenseOut(): Unit =
        runBlocking {
            val s = FakeStore()
            s.expenseRepo.upsert(exp("e1"))
            s.expenseRepo.upsert(exp("e2"))
            val p = bytes(1, 10)
            s.attachmentRepo.add(att("e1", "a1", p), p)
            val folder = MapFolder()
            s.backup.export(folder)
            s.expenseRepo.upsert(exp("e1", date = LocalDate(2026, 11, 2)).copy(updatedAt = t0 + 1.hours))
            folder.files.remove("2026/12/e1.a1.jpg")
            val broken =
                object : AttachmentRepository by s.attachmentRepo {
                    override suspend fun read(id: AttachmentId): ByteArray? =
                        error("attachment $id does not match its SHA-256")
                }
            val report = s.backupWith(broken).export(folder)
            assertEquals(1, report.expenses)
            assertEquals(listOf("2026/11/e1.json"), report.problems.map { it.path })
            assertTrue("2026/12/e2.json" in folder.files)
            // The failed expense's old file stays.
            assertTrue("2026/12/e1.json" in folder.files)
        }

    @Test
    fun aReplacedBudgetDoesNotComeBackFromTheFolder(): Unit =
        runBlocking {
            val s = FakeStore()
            s.budgetRepo.upsert(Budget(BudgetId("bud-a"), null, Money(100, Currency.EUR)))
            val folder = MapFolder()
            s.backup.export(folder)
            s.budgetRepo.delete(BudgetId("bud-a"))
            s.budgetRepo.upsert(Budget(BudgetId("bud-z"), null, Money(999, Currency.EUR)))
            s.backup.export(folder)

            val restored = FakeStore()
            assertEquals(emptyList(), restored.backup.import(folder).problems)
            assertEquals(s.budgets, restored.budgets)
        }

    @Test
    fun anAttachmentMissingAtImportKeepsItsEntryThroughTheNextExport(): Unit =
        runBlocking {
            val old = FakeStore()
            old.expenseRepo.upsert(exp("e1"))
            val photo = bytes(1, 1000)
            old.attachmentRepo.add(att("e1", "a1", photo), photo)
            val folder = MapFolder()
            old.backup.export(folder)
            // Still syncing: the photo is not in the folder yet.
            folder.files.remove("2026/12/e1.a1.jpg")
            val restored = FakeStore()
            assertEquals(
                listOf("2026/12/e1.a1.jpg"),
                restored.backup
                    .import(folder)
                    .problems
                    .map { it.path },
            )
            restored.backup.export(folder)
            assertTrue("a1" in folder.text("2026/12/e1.json"))

            folder.files["2026/12/e1.a1.jpg"] = photo
            val again = FakeStore()
            assertEquals(emptyList(), again.backup.import(folder).problems)
            assertContentEquals(photo, again.attachments.getValue(AttachmentId("a1")).second)
        }

    @Test
    fun aDamagedCarriedAttachmentIsNeitherMovedNorDeleted(): Unit =
        runBlocking {
            val old = FakeStore()
            old.expenseRepo.upsert(exp("e1"))
            val photo = bytes(1, 1000)
            old.attachmentRepo.add(att("e1", "a1", photo), photo)
            val folder = MapFolder()
            old.backup.export(folder)
            folder.files["2026/12/e1.a1.jpg"] = photo.copyOf(500)
            val restored = FakeStore()
            restored.backup.import(folder)
            restored.expenseRepo.upsert(exp("e1", date = LocalDate(2026, 11, 3)).copy(updatedAt = t0 + 1.hours))
            restored.backup.export(folder)

            assertEquals(
                setOf("2026/11/e1.json", "2026/12/e1.a1.jpg"),
                folder.files.keys
                    .filter { it.contains('/') }
                    .toSet(),
            )
            assertTrue("a1" in folder.text("2026/11/e1.json"))
            // The damaged file may still be syncing: it stays, and import reports the photo as missing.
            assertEquals(
                listOf("2026/11/e1.a1.jpg"),
                FakeStore()
                    .backup
                    .import(folder)
                    .problems
                    .map { it.path },
            )
        }

    /** The first read of [flaky] fails, like a provider I/O error. */
    private class FlakyFolder(
        val inner: MapFolder,
        val flaky: String,
    ) : BackupFolder by inner {
        var failed = false

        override fun read(path: String): ByteArray? {
            if (path == flaky && !failed) {
                failed = true
                throw java.io.IOException("provider read failed")
            }
            return inner.read(path)
        }
    }

    @Test
    fun anUnreadableRootFileIsNotOverwritten(): Unit =
        runBlocking {
            val folder = MapFolder()
            val other = FakeStore()
            other.categoryRepo.upsert(Category(CategoryId("cat-only"), "Only in the folder", null, false))
            other.backup.export(folder)
            val phone = FakeStore()
            phone.categoryRepo.upsert(Category(CategoryId("cat-food"), "Food", null, false))
            val report = phone.backup.export(FlakyFolder(folder, "categories.json"))
            assertEquals(listOf("categories.json"), report.problems.map { it.path })
            assertTrue("cat-only" in folder.text("categories.json"))
            // The next export reads it and merges.
            phone.backup.export(folder)
            assertTrue("cat-only" in folder.text("categories.json") && "cat-food" in folder.text("categories.json"))
        }

    @Test
    fun anUnreadableExpenseFileLeavesItsExpenseOutAndKeepsItsFiles(): Unit =
        runBlocking {
            val folder = MapFolder()
            val other = FakeStore()
            other.expenseRepo.upsert(exp("e1"))
            val photo = bytes(1, 10)
            other.attachmentRepo.add(att("e1", "a1", photo), photo)
            other.backup.export(folder)
            val phone = FakeStore()
            phone.expenseRepo.upsert(exp("e1", date = LocalDate(2026, 11, 2)).copy(updatedAt = t0 + 1.hours))
            phone.expenseRepo.upsert(exp("e2"))
            val report = phone.backup.export(FlakyFolder(folder, "2026/12/e1.json"))
            assertEquals(listOf("2026/12/e1.json", "2026/11/e1.json"), report.problems.map { it.path })
            assertTrue(
                "2026/12/e1.json" in folder.files && "2026/12/e1.a1.jpg" in folder.files &&
                    "2026/12/e2.json" in folder.files,
            )
            assertTrue("2026/11/e1.json" !in folder.files)
            // A newer app's file stays untouched on every export, and is reported.
            folder.files["2026/12/e2.json"] =
                folder.text("2026/12/e2.json").replace("\"version\": 1", "\"version\": 2").encodeToByteArray()
            val v2 = folder.files.getValue("2026/12/e2.json")
            assertTrue(
                "2026/12/e2.json" in
                    phone.backup
                        .export(folder)
                        .problems
                        .map { it.path },
            )
            assertContentEquals(v2, folder.files["2026/12/e2.json"])
            // Once readable, e1 moves with its carried photo.
            phone.backup.export(folder)
            assertTrue("a1" in folder.text("2026/11/e1.json") && "2026/11/e1.a1.jpg" in folder.files)
        }

    @Test
    fun aCarriedPhotoThatArrivesLateInAnotherMonthIsMovedNotDeleted(): Unit =
        runBlocking {
            val folder = MapFolder()
            val photo = bytes(1, 10)
            val other = FakeStore()
            other.expenseRepo.upsert(exp("e1", date = LocalDate(2026, 10, 5)))
            other.attachmentRepo.add(att("e1", "a2", photo), photo)
            other.backup.export(folder)
            // The phone lacks a2 (its import could not add it) and the file is still syncing.
            val held = folder.files.remove("2026/10/e1.a2.jpg")!!
            val phone = FakeStore()
            phone.expenseRepo.upsert(exp("e1", date = LocalDate(2026, 11, 5)).copy(updatedAt = t0 + 1.hours))
            phone.backup.export(folder)
            folder.files["2026/10/e1.a2.jpg"] = held
            phone.backup.export(folder)

            assertContentEquals(photo, folder.files["2026/11/e1.a2.jpg"])
            assertTrue("2026/10/e1.a2.jpg" !in folder.files)
            assertEquals(emptyList(), FakeStore().backup.import(folder).problems)
        }

    @Test
    fun anOlderCopyHoldingTheOnlyPhotoKeepsItThroughTheMove(): Unit =
        runBlocking {
            val folder = MapFolder()
            val photo = bytes(1, 10)
            val other = FakeStore()
            other.expenseRepo.upsert(exp("e1", date = LocalDate(2026, 10, 5)))
            other.attachmentRepo.add(att("e1", "a2", photo), photo)
            other.backup.export(folder)
            val moved = exp("e1", date = LocalDate(2026, 11, 5)).copy(updatedAt = t0 + 1.hours)
            folder.files["2026/11/e1.json"] =
                ExportFormat.json
                    .encodeToString(ExpenseFile.serializer(), ExpenseFile(1, moved, listOf(att("e1", "a2", photo))))
                    .encodeToByteArray()
            val phone = FakeStore()
            phone.expenseRepo.upsert(moved)
            phone.backup.export(folder)

            assertContentEquals(photo, folder.files["2026/11/e1.a2.jpg"])
            assertEquals(
                setOf("2026/11/e1.json", "2026/11/e1.a2.jpg"),
                folder.files.keys
                    .filter { it.contains('/') }
                    .toSet(),
            )
        }
}
