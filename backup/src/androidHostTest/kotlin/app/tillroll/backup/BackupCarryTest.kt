package app.tillroll.backup

import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Source
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

private val t0r = Instant.parse("2026-12-16T10:00:00.123Z")

private fun bytesOf(
    seed: Int,
    size: Int,
) = ByteArray(size) { (it * 31 + seed).toByte() }

private fun ex(
    id: String,
    date: LocalDate,
    upd: Instant = t0r,
) = Expense(
    id = ExpenseId(id),
    amount = Money(100, Currency.EUR),
    converted = null,
    occurrence = Occurrence(date, null, TimeZone.of("Europe/Rome")),
    merchant = "m",
    categoryId = null,
    accountId = null,
    source = Source.SCAN,
    sourceRef = null,
    status = ExpenseStatus.CONFIRMED,
    note = "",
    reimbursement = null,
    returnBy = null,
    warrantyUntil = null,
    createdAt = t0r,
    updatedAt = upd,
)

private fun at(
    e: String,
    a: String,
    x: ByteArray,
) = Attachment(AttachmentId(a), ExpenseId(e), AttachmentKind.RECEIPT, "image/jpeg", x.size.toLong(), sha256(x), t0r)

/** Regression tests for the scoped review of the round 4 fix (PR 24): carried files move only with their size. */
class BackupCarryTest {
    // Old folder: e1 in 2026/10 with a2 (carried for a phone lacking it). Phone moves e1 to 2026/11.
    private fun setup(): Pair<MapFolder, ByteArray> =
        runBlocking {
            val folder = MapFolder()
            val photo = bytesOf(1, 100)
            val other = FakeStore()
            other.expenseRepo.upsert(ex("e1", LocalDate(2026, 10, 5)))
            other.attachmentRepo.add(at("e1", "a2", photo), photo)
            other.backup.export(folder)
            folder to photo
        }

    private fun phone() =
        FakeStore().apply {
            runBlocking {
                expenseRepo.upsert(
                    ex(
                        "e1",
                        LocalDate(2026, 11, 5),
                        t0r + 1.hours,
                    ),
                )
            }
        }

    @Test fun anEmptyExportIsAnExportAndARenamedJsonIsReported(): Unit =
        runBlocking {
            val folder = MapFolder()
            FakeStore().backup.export(folder)
            assertTrue(!scan(folder).hasNoExport, "empty export not recognized: ${folder.files.keys}")
            assertTrue(scan(MapFolder()).hasNoExport)
            val (full, _) = setup()
            full.files["2026/10/e1 (1).json"] = full.files.getValue("2026/10/e1.json")
            assertTrue(scan(full).problems.any { it.path == "2026/10/e1 (1).json" })
        }

    @Test fun aPhotoOnlyAnOlderCopyListsIsCarriedNotOrphaned(): Unit =
        runBlocking {
            val (folder, photo) = setup()
            // A newer copy of e1 in 2026/12 without a2 (copied folders); the phone has e1 in 2026/12, no attachments.
            val newer = FakeStore()
            newer.expenseRepo.upsert(ex("e1", LocalDate(2026, 12, 5), t0r + 1.hours))
            val tmp = MapFolder()
            newer.backup.export(tmp)
            folder.files["2026/12/e1.json"] = tmp.files.getValue("2026/12/e1.json")
            newer.backup.export(folder)
            // Restored from the folder: the photo must still be listed and present.
            val restored = FakeStore()
            restored.backup.import(folder)
            val got = restored.attachmentRepo.read(AttachmentId("a2"))
            assertTrue(got != null && got.contentEquals(photo), "orphaned; files=${folder.files.keys}")
        }

    @Test fun aTruncatedCopyAtTheNewPathIsRepairedFromTheGoodOne(): Unit =
        runBlocking {
            val (folder, photo) = setup()
            // An earlier export was cut short mid-copy: truncated file at the new path, old copy and JSON intact.
            folder.files["2026/11/e1.a2.jpg"] = photo.copyOf(40)
            phone().backup.export(folder)
            val good = folder.files.values.any { it.contentEquals(photo) }
            assertTrue(good, "good copy lost; files=${folder.files.keys} deletes=${folder.deletes}")
        }

    @Test fun aPhotoStillSyncingIsNeitherCopiedNorDeleted(): Unit =
        runBlocking {
            val (folder, photo) = setup()
            val held = folder.files.remove("2026/10/e1.a2.jpg")!!
            val p = phone()
            p.backup.export(folder)
            folder.files["2026/10/e1.a2.jpg"] = held.copyOf(30) // still syncing: partial bytes visible
            p.backup.export(folder)
            println("partial: files=${folder.files.mapValues { it.value.size }} deletes=${folder.deletes}")
            assertTrue("2026/10/e1.a2.jpg" in folder.files, "syncing original deleted")
        }

    @Test fun theCopyWithTheRightSizeIsTheOneMoved(): Unit =
        runBlocking {
            val (folder, photo) = setup()
            // Expense moved twice; 2026/09 holds a damaged leftover, 2026/10 the good one. Phone puts it in 2026/12.
            folder.files["2026/09/e1.a2.jpg"] = photo.copyOf(10)
            val p = FakeStore()
            p.expenseRepo.upsert(ex("e1", LocalDate(2026, 12, 5), t0r + 1.hours))
            p.backup.export(folder)
            assertTrue(
                folder.files.values.any {
                    it.contentEquals(photo)
                },
                "good lost; files=${folder.files.mapValues { it.value.size }}",
            )
        }

    @Test fun aFailingReadKeepsEveryFile(): Unit =
        runBlocking {
            val (folder, photo) = setup()
            val f =
                object : BackupFolder by folder {
                    override fun read(path: String): ByteArray? =
                        if (path.endsWith(".jpg")) error("io") else folder.read(path)
                }
            val r = phone().backup.export(f)
            println("throw: $r files=${folder.files.keys}")
            assertTrue(folder.files["2026/10/e1.a2.jpg"]!!.contentEquals(photo))
        }

    @Test fun twoExpensesMoveIndependently(): Unit =
        runBlocking {
            val folder = MapFolder()
            val p1 = bytesOf(1, 50)
            val p2 = bytesOf(2, 60)
            val other = FakeStore()
            other.expenseRepo.upsert(ex("e1", LocalDate(2026, 10, 5)))
            other.expenseRepo.upsert(ex("e2", LocalDate(2026, 10, 6)))
            other.attachmentRepo.add(at("e1", "a1", p1), p1)
            other.attachmentRepo.add(at("e2", "a2", p2), p2)
            other.backup.export(folder)
            folder.files.remove("2026/10/e2.a2.jpg")
            val p = FakeStore()
            p.expenseRepo.upsert(ex("e1", LocalDate(2026, 11, 5), t0r + 1.hours))
            p.expenseRepo.upsert(
                ex(
                    "e2",
                    LocalDate(2026, 11, 6),
                    t0r + 1.hours,
                ),
            )
            p.backup.export(folder)
            println("two: ${folder.files.keys}")
            assertTrue(folder.files["2026/11/e1.a1.jpg"]!!.contentEquals(p1))
            assertTrue("2026/11/e2.json" in folder.files && "a2" in folder.text("2026/11/e2.json"))
        }

    // Review round 6 (PR 24).
    private fun seeded(photo: ByteArray): MapFolder =
        runBlocking {
            val folder = MapFolder()
            val other = FakeStore()
            other.expenseRepo.upsert(ex("e1", LocalDate(2026, 10, 5)))
            other.attachmentRepo.add(at("e1", "a2", photo), photo)
            other.backup.export(folder)
            folder
        }

    @Test fun withNoSizesFromTheProviderACarriedPhotoStillMoves(): Unit =
        runBlocking {
            val photo = ByteArray(100) { it.toByte() }
            val folder = seeded(photo)
            val nul =
                object : BackupFolder by folder {
                    override fun list() = folder.list().mapValues { null as Long? }
                }
            val p = FakeStore()
            p.expenseRepo.upsert(ex("e1", LocalDate(2026, 11, 5), t0r + 1.hours))
            p.backup.export(nul)
            p.backup.export(nul)
            val fresh = FakeStore()
            fresh.backup.import(nul)
            assertTrue(fresh.attachments.isNotEmpty(), "photo unreachable by import: files=${folder.files.keys}")
        }

    @Test fun aShortStoreReadDoesNotReplaceTheGoodCopy(): Unit =
        runBlocking {
            val photo = ByteArray(100) { it.toByte() }
            val folder = seeded(photo)
            val p = FakeStore()
            p.expenseRepo.upsert(ex("e1", LocalDate(2026, 11, 5), t0r + 1.hours))
            p.attachmentRepo.add(at("e1", "a2", photo), photo)
            // Store file damaged (cut short) while its row keeps the size.
            val (meta, _) = p.attachments.getValue(AttachmentId("a2"))
            p.attachments[AttachmentId("a2")] = meta to photo.copyOf(40)
            p.backup.export(folder)
            assertTrue(folder.files.values.any { it.contentEquals(photo) }, "only good copy deleted")
        }

    @Test fun aCopyThatReadsShortIsSkippedForAGoodOne(): Unit =
        runBlocking {
            val photo = ByteArray(100) { it.toByte() }
            val folder = seeded(photo)
            folder.files["2026/09/e1.a2.jpg"] = photo.copyOf()
            val f =
                object : BackupFolder by folder {
                    override fun read(path: String) =
                        if (path ==
                            "2026/09/e1.a2.jpg"
                        ) {
                            photo.copyOf(30)
                        } else {
                            folder.read(path)
                        }
                }
            val p = FakeStore()
            p.expenseRepo.upsert(ex("e1", LocalDate(2026, 12, 5), t0r + 1.hours))
            p.backup.export(f)
            assertTrue(folder.files["2026/12/e1.a2.jpg"]!!.contentEquals(photo))
        }

    // Review round 7 (PR 24).
    private fun noSizes(f: MapFolder) =
        object : BackupFolder by f {
            override fun list() = f.list().mapValues { null as Long? }
        }

    @Test
    fun theOnlyCopyAtItsPathIsNeverRewrittenInPlace(): Unit =
        runBlocking {
            val photo = ByteArray(100) { it.toByte() }
            val folder = seeded(photo)
            val diskFull =
                object : BackupFolder by noSizes(folder) {
                    override fun write(
                        path: String,
                        bytes: ByteArray,
                    ) {
                        if (path.endsWith(".jpg")) {
                            folder.files[path] = ByteArray(0)
                            error("disk full mid-write")
                        }
                        folder.write(path, bytes)
                    }
                }
            val p = FakeStore()
            p.expenseRepo.upsert(ex("e1", LocalDate(2026, 10, 5), t0r + 1.hours))
            p.backup.export(diskFull)
            assertTrue(folder.files["2026/10/e1.a2.jpg"]!!.contentEquals(photo))
        }

    @Test
    fun aCandidateWhoseReadFailsIsSkipped(): Unit =
        runBlocking {
            val photo = ByteArray(100) { it.toByte() }
            val folder = seeded(photo)
            folder.files["2026/09/e1.a2.jpg"] = photo.copyOf()
            val offline =
                object : BackupFolder by noSizes(folder) {
                    override fun read(path: String) =
                        if (path == "2026/09/e1.a2.jpg") error("offline placeholder") else folder.read(path)
                }
            val p = FakeStore()
            p.expenseRepo.upsert(ex("e1", LocalDate(2026, 12, 5), t0r + 1.hours))
            assertTrue(
                p.backup
                    .export(offline)
                    .problems
                    .isEmpty(),
            )
            assertTrue(folder.files["2026/12/e1.a2.jpg"]!!.contentEquals(photo))
        }
}
