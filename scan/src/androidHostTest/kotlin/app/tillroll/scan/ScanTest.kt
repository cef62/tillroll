package app.tillroll.scan

import app.tillroll.scan.receipt.Country
import app.tillroll.scan.receipt.Found
import app.tillroll.scan.receipt.OcrReceipt
import app.tillroll.scan.receipt.ParsedReceipt
import app.tillroll.scan.receipt.ReceiptDate
import app.tillroll.scan.receipt.ReceiptTime
import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountId
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Source
import app.tillroll.shared.expense.ExpenseForm
import app.tillroll.spending.CategoryLearner
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** Matching a scan to a Google Pay draft, the pre-filled form, and saving. Invented data only. */
class ScanTest {
    private val rome = TimeZone.of("Europe/Rome")

    // The receipt prints 08/12/2026 15:32 in Rome (14:32 UTC).
    private val printed = Instant.parse("2026-12-08T14:32:00Z")
    private val eur2345 = Money(2345, Currency.EUR)
    private val now = Instant.parse("2026-12-08T14:40:00Z")

    private fun payment(
        id: String,
        at: Instant?,
        amount: Money = eur2345,
        source: Source = Source.GOOGLE_PAY,
        status: ExpenseStatus = ExpenseStatus.DRAFT,
    ) = Expense(
        id = ExpenseId(id),
        amount = amount,
        converted = null,
        occurrence = if (at != null) Occurrence.of(at, rome) else Occurrence(LocalDate(2026, 12, 8), null, rome),
        merchant = "SumUp *Bottega Verdi",
        categoryId = null,
        accountId = AccountId("acc-card"),
        source = source,
        sourceRef = if (source == Source.GOOGLE_PAY) "wallet:k$id:1" else null,
        status = status,
        note = "",
        reimbursement = null,
        returnBy = null,
        warrantyUntil = null,
        createdAt = Instant.parse("2026-12-08T14:31:00Z"),
        updatedAt = Instant.parse("2026-12-08T14:31:00Z"),
    )

    private fun match(vararg stored: Expense) =
        runBlocking { FakeExpenses(stored.toList()).findPaymentFor(eur2345, printed)?.id?.value }

    // ---- matching (2B gate: same amount within 10 minutes → linked) ----

    @Test
    fun sameAmountWithinTenMinutesIsLinkedBothWays() {
        assertEquals("p", match(payment("p", printed + 3.minutes)))
        assertEquals("p", match(payment("p", printed - 3.minutes)))
        assertEquals("p", match(payment("p", printed)))
    }

    @Test
    fun tenMinutesIsTheInclusiveLimit() {
        assertEquals("p", match(payment("p", printed + 10.minutes)))
        assertEquals("p", match(payment("p", printed - 10.minutes)))
        assertNull(match(payment("p", printed + 10.minutes + 1.milliseconds)))
        assertNull(match(payment("p", printed - 10.minutes - 1.milliseconds)))
    }

    @Test
    fun anotherAmountOrCurrencyIsNotLinked() {
        assertNull(match(payment("p", printed, Money(2346, Currency.EUR))))
        assertNull(match(payment("p", printed, Money(2345, Currency.USD))))
    }

    @Test
    fun onlyGooglePayDraftsWithAnInstantAreLinked() {
        assertNull(match(payment("p", printed, status = ExpenseStatus.CONFIRMED)))
        assertNull(match(payment("p", printed, source = Source.SCAN)))
        assertNull(match(payment("p", printed, source = Source.MANUAL)))
        assertNull(match(payment("p", null)))
    }

    @Test
    fun theNearestPaymentWinsAndATieGoesToTheOlder() {
        assertEquals("near", match(payment("far", printed + 8.minutes), payment("near", printed - 2.minutes)))
        assertEquals("older", match(payment("newer", printed + 4.minutes), payment("older", printed - 4.minutes)))
    }

    @Test
    fun aRepositoryThatReturnsTooMuchIsFilteredAgain() {
        // findNear is a contract; a store that widens it must still not link a payment an hour away.
        val sloppy =
            object : ExpenseRepository by FakeExpenses(listOf(payment("p", printed + 60.minutes))) {
                override suspend fun findNear(
                    amount: Money,
                    at: Instant,
                    window: Duration,
                ) = listOf(payment("p", printed + 60.minutes))
            }
        assertNull(runBlocking { sloppy.findPaymentFor(eur2345, printed) })
    }

    // ---- form ----

    private fun parsed(
        country: Country? = Country.IT,
        total: Long? = 2345,
        date: ReceiptDate? = ReceiptDate(2026, 12, 8),
        time: ReceiptTime? = ReceiptTime(15, 32),
        shop: String? = "BOTTEGA VERDI ",
    ) = ParsedReceipt(
        Found(country, ""),
        Found(total, ""),
        Found(date, ""),
        Found(time, ""),
        Found(shop, ""),
    )

    @Test
    fun formIsPrefilledFromTheParser() {
        val form = scanForm(parsed(), LocalDate(2026, 12, 9))
        assertEquals(ExpenseForm("23.45", Currency.EUR, "2026-12-08", "15:32", "BOTTEGA VERDI"), form)
        assertEquals(eur2345, form.money())
        assertEquals(printed, form.occurrence(rome)?.at)
        assertTrue(form.isValid)
        assertEquals(Currency.USD, scanForm(parsed(Country.US), LocalDate(2026, 12, 9)).currency)
    }

    @Test
    fun missingFieldsAreLeftForTheUserAndDateDefaultsToToday() {
        val form = scanForm(parsed(null, null, null, null, null), LocalDate(2026, 12, 9))
        assertEquals(ExpenseForm("", Currency.EUR, "2026-12-09", "", ""), form)
        assertFalse(form.isValid)
        // No time: valid, but no instant, so it cannot be linked to a payment.
        val noTime = form.copy(amount = "3", merchant = "Bar")
        assertTrue(noTime.isValid)
        assertNull(noTime.occurrence(rome)?.at)
    }

    // Review round 1 (PR 26): the number keyboard has no colon; seconds and out-of-range instants crashed the form.
    @Test
    fun timeTypedWithoutAColonIsReadAndSecondsAreRefused() {
        val form = ExpenseForm("3", Currency.EUR, "2026-12-08", "1532", "Bar")
        assertEquals(LocalTime(15, 32), form.localTime())
        assertEquals(LocalTime(15, 32), form.copy(time = "15.32").localTime())
        assertEquals(LocalTime(9, 5), form.copy(time = "905").localTime())
        assertNull(form.copy(time = "15:32:07").localTime())
        assertNull(form.copy(time = "15:32:07.1234").localTime())
        assertNull(form.copy(time = "2460").localTime())
        assertFalse(form.copy(time = "15:32:07.1234").isValid)
    }

    @Test
    fun anInstantOutsideTheDomainYearsMakesTheFormInvalidNotACrash() {
        val early = ExpenseForm("3", Currency.EUR, "1900-01-01", "00:30", "Bar")
        assertNull(early.occurrence(rome))
        val late = early.copy(date = "9999-12-31", time = "23:30")
        assertNull(late.occurrence(TimeZone.of("America/New_York")))
        assertTrue(early.copy(time = "").occurrence(rome) != null)
    }

    @Test
    fun typedValuesAreReadOrRefused() {
        val form = ExpenseForm("23,45", Currency.EUR, "2026-12-08", "9:05", "Bar")
        assertEquals(eur2345, form.money())
        assertEquals(LocalTime(9, 5), form.localTime())
        assertNull(form.copy(amount = "0").money())
        assertNull(form.copy(amount = "1.234,56").money())
        assertNull(form.copy(amount = "2.345").money())
        assertEquals(Money(-500, Currency.EUR), form.copy(amount = "-5").money())
        assertFalse(form.copy(time = "25:00").isValid)
        assertFalse(form.copy(date = "2026-02-30").isValid)
        assertFalse(form.copy(date = "0999-01-01").isValid)
        assertFalse(form.copy(merchant = "  ").isValid)
        assertFalse(form.copy(returnBy = "2027-13-01").isValid)
        assertFalse(form.copy(warrantyUntil = "soon").isValid)
        assertTrue(form.copy(returnBy = " ", warrantyUntil = "2028-12-31").isValid)
    }

    // ---- saving ----

    private fun saver(
        expenses: FakeExpenses,
        attachments: FakeAttachments,
    ) = ScanSaver(expenses, attachments, FakeAccounts()) { now }

    private val jpeg = byteArrayOf(1, 2, 3)
    private val scan = ScannedReceipt(jpeg, "a".repeat(64), OcrReceipt(lines = emptyList()))
    private val form = ExpenseForm("23.45", Currency.EUR, "2026-12-08", "15:32", " Bottega Verdi ")

    @Test
    fun aScanWithoutPaymentBecomesAConfirmedScanExpenseWithItsReceipt() {
        val expenses = FakeExpenses()
        val attachments = FakeAttachments(expenses)
        val id = runBlocking { saver(expenses, attachments).save(form, rome, scan, null).id }
        val saved = expenses.byId.getValue(id)
        assertEquals(Source.SCAN, saved.source)
        assertEquals(ExpenseStatus.CONFIRMED, saved.status)
        assertEquals(eur2345, saved.amount)
        assertEquals("Bottega Verdi", saved.merchant)
        assertEquals(printed, saved.occurrence.at)
        assertEquals(now, saved.createdAt)
        val (attachment, bytes) = attachments.stored.values.single()
        assertEquals(id, attachment.expenseId)
        assertEquals(AttachmentKind.RECEIPT, attachment.kind)
        assertEquals("image/jpeg", attachment.mimeType)
        assertEquals(3L, attachment.sizeBytes)
        assertTrue(bytes.contentEquals(jpeg))
    }

    @Test
    fun aLinkedScanConfirmsTheDraftAndKeepsItsSourceAccountAndInstant() {
        val draft = payment("p", printed + 2.minutes)
        val expenses = FakeExpenses(listOf(draft))
        val attachments = FakeAttachments(expenses)
        val withDates = form.copy(returnBy = "2027-01-07", warrantyUntil = "2028-12-08")
        val id = runBlocking { saver(expenses, attachments).save(withDates, rome, scan, draft).id }
        assertEquals(draft.id, id)
        assertEquals(1, expenses.byId.size)
        val saved = expenses.byId.getValue(id)
        assertEquals(
            draft.copy(
                merchant = "Bottega Verdi",
                status = ExpenseStatus.CONFIRMED,
                returnBy = LocalDate(2027, 1, 7),
                warrantyUntil = LocalDate(2028, 12, 8),
                updatedAt = now,
            ),
            saved,
        )
        assertEquals(
            draft.id,
            attachments.stored.values
                .single()
                .first.expenseId,
        )
    }

    // Z2 gate: the learner learns the category the user confirmed, never its own unseen guess (ADR 0100).
    @Test
    fun confirmingAScanWithAnEditedCategoryTeachesTheEditedOne() {
        val bar = Category(CategoryId("bar"), "Bar", null, archived = false)
        val food = Category(CategoryId("food"), "Food", null, archived = false)
        val earlier =
            payment("old", printed - 60.minutes, source = Source.MANUAL, status = ExpenseStatus.CONFIRMED)
                .copy(merchant = "Bottega Verdi", categoryId = bar.id)
        val expenses = FakeExpenses(listOf(earlier))
        val attachments = FakeAttachments(expenses)
        val learned = { runBlocking { CategoryLearner.learn(expenses.all(), listOf(bar, food)) } }
        val suggested = learned().suggest(form.merchant)
        assertEquals(bar.id, suggested)
        // The form shows the suggestion; the user picks Food instead and saves.
        val edited = form.copy(categoryId = suggested).copy(categoryId = food.id, categoryChosen = true)
        val id = runBlocking { saver(expenses, attachments).save(edited, rome, scan, null).id }
        assertEquals(food.id, expenses.byId.getValue(id).categoryId)
        assertEquals(food.id, learned().suggest("BOTTEGA VERDI"))
    }

    @Test
    fun aDraftConfirmedMeanwhileIsNotOverwritten() {
        val draft = payment("p", printed)
        val expenses = FakeExpenses(listOf(draft.copy(status = ExpenseStatus.CONFIRMED, merchant = "Edited")))
        val attachments = FakeAttachments(expenses)
        val id = runBlocking { saver(expenses, attachments).save(form, rome, scan, draft).id }
        assertTrue(id != draft.id)
        assertEquals("Edited", expenses.byId.getValue(draft.id).merchant)
        assertEquals(Source.SCAN, expenses.byId.getValue(id).source)
    }

    // Review round 1 (PR 26): Back during the save cancelled it after Room had committed the draft.
    @Test
    fun aSaveRunsToTheEndEvenWhenItsCallerIsCancelled() {
        val draft = payment("p", printed)
        val expenses = FakeExpenses(listOf(draft))
        val attachments = FakeAttachments(expenses)
        runBlocking {
            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    saver(expenses, attachments).save(form, rome, scan, draft).id
                }
            assertFalse(job.isCompleted, "the save must still be running when it is cancelled")
            job.cancel()
            job.join()
        }
        assertEquals(ExpenseStatus.CONFIRMED, expenses.byId.getValue(draft.id).status)
        assertEquals(
            draft.id,
            attachments.stored.values
                .single()
                .first.expenseId,
        )
    }

    @Test
    fun aMatchThatNoLongerFitsTheFormIsNotLinked() {
        // The match was looked up at 15:32; the user then changed the time to 16:32 and saved at once.
        val draft = payment("p", printed)
        val expenses = FakeExpenses(listOf(draft))
        val attachments = FakeAttachments(expenses)
        val id =
            runBlocking { saver(expenses, attachments).save(form.copy(time = "16:32"), rome, scan, draft).id }
        assertTrue(id != draft.id)
        assertEquals(ExpenseStatus.DRAFT, expenses.byId.getValue(draft.id).status)
    }

    @Test
    fun aFailedAttachmentLeavesNoNewExpense() {
        val expenses = FakeExpenses()
        val attachments = FakeAttachments(expenses, failAdd = true)
        assertFailsWith<IllegalStateException> {
            runBlocking { saver(expenses, attachments).save(form, rome, scan, null).id }
        }
        assertTrue(expenses.byId.isEmpty())
    }

    @Test
    fun aFailedConfirmLeavesTheDraftWithoutTheReceipt() {
        val draft = payment("p", printed)
        val expenses = FakeExpenses(listOf(draft), failUpsert = true)
        val attachments = FakeAttachments(expenses)
        assertFailsWith<IllegalStateException> {
            runBlocking { saver(expenses, attachments).save(form, rome, scan, draft).id }
        }
        assertEquals(draft, expenses.byId.getValue(draft.id))
        assertTrue(attachments.stored.isEmpty())
    }

    @Test
    fun anInvalidFormIsRefusedBeforeAnythingIsStored() {
        val expenses = FakeExpenses()
        val attachments = FakeAttachments(expenses)
        assertFailsWith<IllegalArgumentException> {
            runBlocking { saver(expenses, attachments).save(form.copy(amount = ""), rome, scan, null) }
        }
        assertTrue(expenses.byId.isEmpty() && attachments.stored.isEmpty())
    }
}

/** In-memory store with the same findNear contract as :data (amount and currency equal, instant within bounds). */
private class FakeExpenses(
    initial: List<Expense> = emptyList(),
    private val failUpsert: Boolean = false,
) : ExpenseRepository {
    val byId = initial.associateBy { it.id }.toMutableMap()

    override fun observeMonth(month: YearMonth): Flow<List<Expense>> = flowOf(byId.values.toList())

    override fun observeDrafts(): Flow<List<Expense>> = flowOf(byId.values.filter { it.status == ExpenseStatus.DRAFT })

    override suspend fun get(id: ExpenseId) = byId[id]

    override suspend fun all() = byId.values.toList()

    override suspend fun withReminderFrom(from: LocalDate) = emptyList<Expense>()

    override suspend fun findBySourceRef(
        source: Source,
        ref: String,
    ) = byId.values.firstOrNull { it.source == source && it.sourceRef == ref }

    override suspend fun findNear(
        amount: Money,
        at: Instant,
        window: Duration,
    ) = byId.values.filter { e ->
        e.amount == amount &&
            e.occurrence.at?.let { it in (at - window)..(at + window) } == true
    }

    override suspend fun upsert(expense: Expense) {
        // Suspends like a real store, so a caller can be cancelled in the middle of a save.
        yield()
        check(!failUpsert) { "disk full" }
        byId[expense.id] = expense
    }

    override suspend fun delete(id: ExpenseId) {
        byId.remove(id)
    }
}

private class FakeAccounts : AccountRepository {
    val byId = mutableMapOf<AccountId, Account>()

    override fun observeAll(): Flow<List<Account>> = flowOf(byId.values.toList())

    override suspend fun get(id: AccountId) = byId[id]

    override suspend fun findByWalletLabel(label: String) = byId.values.firstOrNull { it.walletLabel == label }

    override suspend fun upsert(account: Account) {
        byId[account.id] = account
    }
}

private class FakeAttachments(
    private val expenses: FakeExpenses,
    private val failAdd: Boolean = false,
) : AttachmentRepository {
    val stored = mutableMapOf<AttachmentId, Pair<Attachment, ByteArray>>()

    override suspend fun list(expenseId: ExpenseId) =
        stored.values.map { it.first }.filter { it.expenseId == expenseId }

    override suspend fun add(
        attachment: Attachment,
        bytes: ByteArray,
    ) {
        check(!failAdd) { "disk full" }
        check(attachment.expenseId in expenses.byId) { "no expense" }
        stored[attachment.id] = attachment to bytes
    }

    override suspend fun read(id: AttachmentId) = stored[id]?.second

    override suspend fun delete(id: AttachmentId) {
        stored.remove(id)
    }
}
