package app.tillroll.shared.expense

import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountId
import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Reimbursement
import app.tillroll.shared.domain.ReimbursementStatus
import app.tillroll.shared.domain.Source
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
import kotlin.time.Instant

/** The shared expense form (ADR 0160): every validation rule, and save, edit and confirm through the saver. */
class ExpenseFormTest {
    private val rome = TimeZone.of("Europe/Rome")
    private val newYork = TimeZone.of("America/New_York")
    private val now = Instant.parse("2027-01-05T18:00:00Z")
    private val form = ExpenseForm("23.45", Currency.USD, "2027-01-05", "12:30", " Joe's Diner ")

    // ---- validation ----

    @Test
    fun amountsAreMinorUnitsOfTheCurrencyAndZeroIsRefused() {
        assertEquals(Money(2345, Currency.USD), form.money())
        assertEquals(Money(2345, Currency.USD), form.copy(amount = "23,45").money())
        assertEquals(Money(-500, Currency.USD), form.copy(amount = "-5").money())
        assertNull(form.copy(amount = "0").money())
        assertNull(form.copy(amount = "2.345").money(), "three decimals is not a USD amount")
        assertNull(form.copy(amount = "1.234,56").money())
        assertNull(form.copy(amount = "$3").money())
        assertNull(form.copy(amount = "99999999999999999").money(), "past 2^53 minor units")
        assertFalse(form.copy(amount = "").isValid)
    }

    @Test
    fun theConvertedAmountIsOptionalInAnotherCurrencyWithTheSameSign() {
        assertTrue(form.isValid)
        assertEquals(Currency.EUR, form.convertedCurrency)
        val withEur = form.copy(converted = "21,57")
        assertTrue(withEur.isValid)
        assertEquals(Money(2157, Currency.EUR), withEur.convertedMoney())
        assertFalse(withEur.copy(convertedCurrency = Currency.USD).isValid, "same currency as the charge")
        assertFalse(withEur.copy(converted = "0").isValid)
        assertFalse(withEur.copy(converted = "abc").isValid)
        assertFalse(withEur.copy(converted = "-21.57").isValid, "a charge converted as a refund")
        assertTrue(withEur.copy(amount = "-23.45", converted = "-21.57").isValid)
        assertTrue(form.copy(converted = " ").isValid)
    }

    @Test
    fun switchingTheCurrencyMovesTheConvertedOneAway() {
        val eur = form.copy(converted = "21.57").withCurrency(Currency.EUR)
        assertEquals(Currency.EUR, eur.currency)
        assertEquals(Currency.USD, eur.convertedCurrency)
        assertTrue(eur.isValid)
    }

    @Test
    fun datesMustBeRealAndInTheDomainYears() {
        assertFalse(form.copy(date = "2027-02-30").isValid)
        assertFalse(form.copy(date = "0999-01-01").isValid)
        assertFalse(form.copy(date = "5 Jan").isValid)
        assertFalse(form.copy(returnBy = "2027-13-01").isValid)
        assertFalse(form.copy(warrantyUntil = "10000-01-01").isValid)
        assertTrue(form.copy(returnBy = " ", warrantyUntil = "2029-01-05").isValid)
        // The number keyboard has no hyphen: YYYYMMDD reads as the same date.
        assertEquals(LocalDate(2027, 1, 5), form.copy(date = "20270105").localDate())
        assertFalse(form.copy(date = "20270230").isValid)
        // Valid as text, but 00:30 on 1 January 1900 in Rome is still 1899 in UTC: refused, not a crash.
        assertNull(form.copy(date = "1900-01-01", time = "00:30").occurrence(rome))
    }

    @Test
    fun timesAreOptionalAndReadWithoutAColon() {
        assertEquals(LocalTime(15, 32), form.copy(time = "1532").localTime())
        assertEquals(LocalTime(9, 5), form.copy(time = "9.05").localTime())
        assertNull(form.copy(time = "15:32:07").localTime())
        assertFalse(form.copy(time = "2460").isValid)
        assertTrue(form.copy(time = "").isValid)
        assertNull(form.copy(time = "").occurrence(newYork)?.at)
    }

    @Test
    fun aBlankShopIsRefused() {
        assertFalse(form.copy(merchant = "  ").isValid)
    }

    // ---- saving ----

    private val expenses = FakeExpenses()
    private val attachments = FakeAttachments(expenses)
    private val accounts = FakeAccounts()
    private val saver = ExpenseSaver(expenses, attachments, accounts) { now }
    private val photo = NewAttachment(byteArrayOf(1, 2, 3), "image/jpeg", "a".repeat(64), AttachmentKind.RECEIPT)

    @Test
    fun saveThenEditRoundTripsEveryField() {
        val full =
            form.copy(
                converted = "21.57",
                categoryId = CategoryId("food"),
                categoryChosen = true,
                note = " team lunch ",
                work = true,
                reimbursementStatus = ReimbursementStatus.CLAIMED,
                returnBy = "2027-01-19",
                warrantyUntil = "2029-01-05",
                cash = true,
            )
        val saved = runBlocking { saver.save(full, null, newYork, add = listOf(photo)) }
        assertEquals(saved, expenses.byId.getValue(saved.id))
        assertEquals(Money(2345, Currency.USD), saved.amount)
        assertEquals(Money(2157, Currency.EUR), saved.converted)
        assertEquals(Occurrence.of(LocalDate(2027, 1, 5), LocalTime(12, 30), newYork), saved.occurrence)
        assertEquals("Joe's Diner", saved.merchant)
        assertEquals("team lunch", saved.note)
        assertEquals(Reimbursement(ReimbursementStatus.CLAIMED, null), saved.reimbursement)
        assertEquals(Source.MANUAL, saved.source)
        assertEquals(ExpenseStatus.CONFIRMED, saved.status)
        assertEquals(AccountKind.CASH, accounts.byId.getValue(saved.accountId!!).kind)
        assertEquals(
            saved.id,
            attachments.stored.values
                .single()
                .first.expenseId,
        )

        // Reopened, the form shows what was saved (trimmed), and saving it unchanged changes nothing but the time.
        val reopened = ExpenseForm.of(saved, cash = true)
        assertEquals(full.copy(merchant = "Joe's Diner", note = "team lunch"), reopened)
        val later = Instant.parse("2027-01-06T08:00:00Z")
        val again = runBlocking { ExpenseSaver(expenses, attachments, accounts) { later }.save(reopened, saved, rome) }
        assertEquals(saved.copy(updatedAt = later), again)
        assertEquals(1, accounts.byId.size, "the cash account is reused")
    }

    @Test
    fun anEditKeepsTheStoredInstantUnlessTheDateOrTimeChanges() {
        val draft = draft()
        expenses.byId[draft.id] = draft
        val untouched = runBlocking { saver.save(ExpenseForm.of(draft, false), draft, rome) }
        assertEquals(draft.occurrence, untouched.occurrence, "milliseconds and New York zone kept")
        val moved =
            runBlocking { saver.save(ExpenseForm.of(draft, false).copy(time = "13:00"), untouched, rome) }
        assertEquals(Occurrence.of(LocalDate(2027, 1, 5), LocalTime(13, 0), newYork), moved.occurrence)
    }

    @Test
    fun savingADraftConfirmsItAndKeepsSourceReferenceAndCardAccount() {
        val draft = draft()
        expenses.byId[draft.id] = draft
        val form = ExpenseForm.of(draft, false)
        assertFalse(form.categoryChosen, "a draft's empty category is open to a suggestion")
        val saved = runBlocking { saver.save(form.copy(categoryId = CategoryId("food")), draft, rome) }
        assertEquals(
            draft.copy(status = ExpenseStatus.CONFIRMED, categoryId = CategoryId("food"), updatedAt = now),
            saved,
        )
    }

    @Test
    fun cardUnlinksTheCashAccountAndCashLeavesAWalletCardForCash() {
        val draft = draft()
        expenses.byId[draft.id] = draft
        val cash = runBlocking { saver.save(ExpenseForm.of(draft, false).copy(cash = true), draft, rome) }
        val cashId =
            accounts.byId.values
                .single { it.kind == AccountKind.CASH }
                .id
        assertEquals(cashId, cash.accountId)
        val card = runBlocking { saver.save(ExpenseForm.of(cash, true).copy(cash = false), cash, rome) }
        assertNull(card.accountId)
    }

    @Test
    fun aConfirmedExpenseKeepsItsChoiceOfNoCategory() {
        val confirmed = draft().copy(status = ExpenseStatus.CONFIRMED)
        assertTrue(ExpenseForm.of(confirmed, false).categoryChosen)
    }

    @Test
    fun workOffDropsTheReimbursementAndWorkOnKeepsTheReimbursedAmount() {
        val back = Reimbursement(ReimbursementStatus.REIMBURSED, Money(2000, Currency.EUR))
        val stored = draft().copy(reimbursement = back)
        expenses.byId[stored.id] = stored
        val kept = runBlocking { saver.save(ExpenseForm.of(stored, false), stored, rome) }
        assertEquals(back, kept.reimbursement)
        val off = runBlocking { saver.save(ExpenseForm.of(kept, false).copy(work = false), kept, rome) }
        assertNull(off.reimbursement)
    }

    @Test
    fun removedAttachmentsAreDeletedOnlyIfTheyBelongToTheExpense() {
        val saved = runBlocking { saver.save(form, null, newYork, add = listOf(photo)) }
        val other = runBlocking { saver.save(form, null, newYork, add = listOf(photo)) }
        val mine =
            attachments.stored.values
                .single { it.first.expenseId == saved.id }
                .first.id
        val theirs =
            attachments.stored.values
                .single { it.first.expenseId == other.id }
                .first.id
        runBlocking { saver.save(ExpenseForm.of(saved, false), saved, rome, remove = setOf(mine, theirs)) }
        assertEquals(setOf(theirs), attachments.stored.keys)
    }

    // Review round 1 (PR 33): a failed removal threw after the save committed, and a retry stored the photo twice.
    @Test
    fun aFailedRemovalStillCountsAsASave() {
        val saved = runBlocking { saver.save(form, null, newYork, add = listOf(photo)) }
        val old = attachments.stored.keys.single()
        attachments.failDelete = true
        val edited =
            runBlocking {
                saver.save(
                    ExpenseForm.of(saved, false).copy(note = "x"),
                    saved,
                    rome,
                    add = listOf(photo),
                    remove = setOf(old),
                )
            }
        assertEquals("x", expenses.byId.getValue(saved.id).note)
        assertEquals(edited, expenses.byId.getValue(saved.id))
        assertEquals(2, attachments.stored.size, "the old file stays, the new one is stored once")
    }

    @Test
    fun aFailedAttachmentLeavesNoNewExpense() {
        attachments.failOnAdd = 2
        assertFailsWith<IllegalStateException> {
            runBlocking { saver.save(form, null, newYork, add = listOf(photo, photo)) }
        }
        assertTrue(expenses.byId.isEmpty())
        assertTrue(attachments.stored.isEmpty(), "the first file is removed too")
    }

    // Copilot review (PR 33): a failed file cleanup skipped the expense row's rollback.
    @Test
    fun aFailedCleanupStillRollsBackTheNewExpense() {
        attachments.failOnAdd = 2
        attachments.failDelete = true
        assertFailsWith<IllegalStateException> {
            runBlocking { saver.save(form, null, newYork, add = listOf(photo, photo)) }
        }
        assertTrue(expenses.byId.isEmpty())
    }

    @Test
    fun anAttachmentOverTheCapIsRefused() {
        assertFailsWith<IllegalArgumentException> {
            NewAttachment(ByteArray(NewAttachment.MAX_BYTES + 1), "image/jpeg", "a".repeat(64), AttachmentKind.PROOF)
        }
        assertFailsWith<IllegalArgumentException> {
            NewAttachment(ByteArray(0), "image/jpeg", "a".repeat(64), AttachmentKind.PROOF)
        }
    }

    @Test
    fun aFailedAttachmentOnAnEditRestoresTheStoredExpense() {
        val draft = draft()
        expenses.byId[draft.id] = draft
        attachments.failOnAdd = 1
        assertFailsWith<IllegalStateException> {
            runBlocking { saver.save(ExpenseForm.of(draft, false).copy(note = "x"), draft, rome, add = listOf(photo)) }
        }
        assertEquals(draft, expenses.byId.getValue(draft.id))
    }

    @Test
    fun anExpenseDeletedMeanwhileIsNotBroughtBack() {
        val draft = draft()
        assertFailsWith<IllegalArgumentException> {
            runBlocking {
                saver.save(
                    ExpenseForm.of(draft, false),
                    draft,
                    rome,
                )
            }
        }
        assertTrue(expenses.byId.isEmpty())
    }

    @Test
    fun anInvalidFormIsRefusedBeforeAnythingIsStored() {
        for (bad in listOf(form.copy(amount = ""), form.copy(converted = "1", convertedCurrency = Currency.USD))) {
            assertFailsWith<IllegalArgumentException> { runBlocking { saver.save(bad, null, newYork) } }
        }
        assertTrue(expenses.byId.isEmpty() && accounts.byId.isEmpty())
    }

    @Test
    fun aSaveRunsToTheEndEvenWhenItsCallerIsCancelled() {
        runBlocking {
            val job =
                launch(start = CoroutineStart.UNDISPATCHED) { saver.save(form, null, newYork, add = listOf(photo)) }
            assertFalse(job.isCompleted, "the save must still be running when it is cancelled")
            job.cancel()
            job.join()
        }
        assertEquals(1, expenses.byId.size)
        assertEquals(1, attachments.stored.size)
    }

    private fun draft() =
        Expense(
            id = ExpenseId("gp-1"),
            amount = Money(2345, Currency.USD),
            converted = Money(2157, Currency.EUR),
            occurrence = Occurrence.of(Instant.parse("2027-01-05T17:30:12.345Z"), newYork),
            merchant = "JOES DINER",
            categoryId = null,
            accountId = AccountId("acc-card"),
            source = Source.GOOGLE_PAY,
            sourceRef = "wallet:k1:1799170212345",
            status = ExpenseStatus.DRAFT,
            note = "",
            reimbursement = null,
            returnBy = null,
            warrantyUntil = null,
            createdAt = Instant.parse("2027-01-05T17:30:13Z"),
            updatedAt = Instant.parse("2027-01-05T17:30:13Z"),
        )
}

private class FakeExpenses : ExpenseRepository {
    val byId = mutableMapOf<ExpenseId, Expense>()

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
    ) = emptyList<Expense>()

    override suspend fun upsert(expense: Expense) {
        // Suspends like a real store, so a caller can be cancelled in the middle of a save.
        yield()
        byId[expense.id] = expense
    }

    override suspend fun delete(id: ExpenseId) {
        byId.remove(id)
    }
}

private class FakeAttachments(
    private val expenses: FakeExpenses,
) : AttachmentRepository {
    val stored = mutableMapOf<AttachmentId, Pair<Attachment, ByteArray>>()

    /** The nth add (from 1) fails; 0 never. */
    var failOnAdd = 0
    var failDelete = false
    private var adds = 0

    override suspend fun list(expenseId: ExpenseId) =
        stored.values.map { it.first }.filter { it.expenseId == expenseId }

    override suspend fun add(
        attachment: Attachment,
        bytes: ByteArray,
    ) {
        check(++adds != failOnAdd) { "disk full" }
        check(attachment.expenseId in expenses.byId) { "no expense" }
        stored[attachment.id] = attachment to bytes
    }

    override suspend fun read(id: AttachmentId) = stored[id]?.second

    override suspend fun delete(id: AttachmentId) {
        check(!failDelete) { "disk error" }
        stored.remove(id)
    }
}

private class FakeAccounts : AccountRepository {
    val byId = mutableMapOf<AccountId, Account>()
    private val flow = MutableStateFlow<List<Account>>(emptyList())

    override fun observeAll(): Flow<List<Account>> = flow

    override suspend fun get(id: AccountId) = byId[id]

    override suspend fun findByWalletLabel(label: String) = byId.values.firstOrNull { it.walletLabel == label }

    override suspend fun upsert(account: Account) {
        byId[account.id] = account
        flow.value = byId.values.toList()
    }
}
