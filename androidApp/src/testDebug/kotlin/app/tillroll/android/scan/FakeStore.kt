package app.tillroll.android.scan

import app.tillroll.scan.ReceiptScanner
import app.tillroll.scan.ScannedReceipt
import app.tillroll.scan.receipt.OcrLine
import app.tillroll.scan.receipt.OcrReceipt
import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountId
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.CategoryRepository
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Source
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlin.time.Duration
import kotlin.time.Instant

// Invented data for the scan UI tests. No real receipt.

val ROME = TimeZone.of("Europe/Rome")
val NOW = Instant.parse("2026-12-08T14:40:00Z")

/** A receipt printed 08-12-2026 15:32 in Rome, EUR 23.45. */
val SCANNED =
    ScannedReceipt(
        jpeg = byteArrayOf(-1, -40, -1, -32),
        sha256 = "0".repeat(64),
        ocr =
            OcrReceipt(
                lines =
                    listOf(
                        OcrLine("BOTTEGA VERDI"),
                        OcrLine("Via dei Fiori 12"),
                        OcrLine("TOTALE COMPLESSIVO 23,45"),
                        OcrLine("PAGAMENTO ELETTRONICO 23,45"),
                        OcrLine("08-12-2026 15:32"),
                    ),
            ),
    )

/** The Google Pay draft for the same purchase, posted three minutes after the printed time. */
val DRAFT =
    Expense(
        id = ExpenseId("draft-1"),
        amount = Money(2345, Currency.EUR),
        converted = null,
        occurrence = Occurrence.of(Instant.parse("2026-12-08T14:35:00Z"), ROME),
        merchant = "SumUp *Bottega Verdi",
        categoryId = null,
        accountId = AccountId("acc-card"),
        source = Source.GOOGLE_PAY,
        sourceRef = "wallet:k1:1796740500000",
        status = ExpenseStatus.DRAFT,
        note = "",
        reimbursement = null,
        returnBy = null,
        warrantyUntil = null,
        createdAt = Instant.parse("2026-12-08T14:35:01Z"),
        updatedAt = Instant.parse("2026-12-08T14:35:01Z"),
    )

/** Returns [result] on the first scan; later scans return it too, or throw when [failAfterFirst]. */
class FakeScanner(
    private val result: ScannedReceipt?,
    private val failAfterFirst: Boolean = false,
) : ReceiptScanner {
    var calls = 0

    override suspend fun scan(): ScannedReceipt? {
        calls++
        check(calls == 1 || !failAfterFirst) { "camera unavailable" }
        return result
    }
}

/** In-memory store with the :data findNear contract (equal amount and currency, instant within the bounds). */
class FakeExpenses(
    vararg initial: Expense,
) : ExpenseRepository {
    val byId = initial.associateBy { it.id }.toMutableMap()

    override fun observeMonth(month: YearMonth) = flowOf(byId.values.toList())

    override fun observeDrafts() = flowOf(byId.values.filter { it.status == ExpenseStatus.DRAFT })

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
        byId[expense.id] = expense
    }

    override suspend fun delete(id: ExpenseId) {
        byId.remove(id)
    }
}

class FakeAttachments : AttachmentRepository {
    val stored = mutableMapOf<AttachmentId, Attachment>()

    override suspend fun list(expenseId: ExpenseId) = stored.values.filter { it.expenseId == expenseId }

    override suspend fun add(
        attachment: Attachment,
        bytes: ByteArray,
    ) {
        stored[attachment.id] = attachment
    }

    override suspend fun read(id: AttachmentId): ByteArray? = null

    override suspend fun delete(id: AttachmentId) {
        stored.remove(id)
    }
}

class FakeCategories(
    vararg initial: Category,
) : CategoryRepository {
    val all = MutableStateFlow(initial.toList())

    override fun observeAll(): Flow<List<Category>> = all

    override suspend fun get(id: CategoryId) = all.value.firstOrNull { it.id == id }

    override suspend fun upsert(category: Category) {
        all.value = all.value.filter { it.id != category.id } + category
    }
}

class FakeAccounts(
    vararg initial: Account,
) : AccountRepository {
    val all = MutableStateFlow(initial.toList())

    override fun observeAll(): Flow<List<Account>> = all

    override suspend fun get(id: AccountId) = all.value.firstOrNull { it.id == id }

    override suspend fun findByWalletLabel(label: String) = all.value.firstOrNull { it.walletLabel == label }

    override suspend fun upsert(account: Account) {
        all.value = all.value.filter { it.id != account.id } + account
    }
}

val BAR = Category(CategoryId("cat-bar"), "Bar", null, archived = false)
val FOOD = Category(CategoryId("cat-food"), "Food", null, archived = false)
