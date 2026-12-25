package app.tillroll.scan

import app.tillroll.scan.receipt.Country
import app.tillroll.scan.receipt.OcrReceipt
import app.tillroll.scan.receipt.ParsedReceipt
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Source
import app.tillroll.shared.expense.ExpenseForm
import app.tillroll.shared.expense.ExpenseSaver
import app.tillroll.shared.expense.NewAttachment
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** One scanned page: the JPEG the document scanner produced and what text recognition read from it (ADR 0020). */
class ScannedReceipt(
    val jpeg: ByteArray,
    /** SHA-256 of [jpeg], 64 lowercase hex digits (the attachment store checks it). */
    val sha256: String,
    val ocr: OcrReceipt,
)

/** The platform's scanner and text recognition. Returns null when the user closes the scanner without a scan. */
fun interface ReceiptScanner {
    suspend fun scan(): ScannedReceipt?
}

/** A scan and a Google Pay payment are the same purchase when the amounts are equal and the times this close. */
val MATCH_WINDOW = 10.minutes

/**
 * The Google Pay draft this scan pays for: same amount and currency, posted within [MATCH_WINDOW] of the receipt's
 * printed time (bounds included), still a draft. The nearest in time wins; a tie goes to the older payment, so the
 * result does not depend on the store's order.
 */
suspend fun ExpenseRepository.findPaymentFor(
    amount: Money,
    at: Instant,
): Expense? =
    findNear(amount, at, MATCH_WINDOW)
        .filter { it.source == Source.GOOGLE_PAY && it.status == ExpenseStatus.DRAFT }
        .mapNotNull { e -> e.occurrence.at?.let { e to (it - at).absoluteValue } }
        .filter { it.second <= MATCH_WINDOW }
        .minWithOrNull(compareBy({ it.second }, { it.first.occurrence.at }, { it.first.id.value }))
        ?.first

/**
 * The shared expense form (ADR 0160) pre-filled from the parser; a field the parser did not find is left for the
 * user. No date read: [today], the most likely date of a receipt scanned right after paying.
 */
fun scanForm(
    parsed: ParsedReceipt,
    today: LocalDate,
): ExpenseForm {
    val currency = if (parsed.country.value == Country.US) Currency.USD else Currency.EUR
    return ExpenseForm(
        amount = parsed.total.value?.let { Money(it, currency).toDecimal() } ?: "",
        currency = currency,
        date = (parsed.date.value?.let { LocalDate(it.year, it.month, it.day) } ?: today).toString(),
        time = parsed.time.value?.toString() ?: "",
        merchant = parsed.shop.value?.trim() ?: "",
    )
}

/**
 * Saves a confirmed scan through [ExpenseSaver]: a new [Source.SCAN] expense, or, when [payment] is given and still
 * matches, that Google Pay draft confirmed with the form applied and the receipt attached (it keeps its source,
 * reference, account and exact instant, ADR 0050). Either both the expense and its attachment are stored or, on
 * failure, neither change stays.
 */
class ScanSaver(
    private val expenses: ExpenseRepository,
    private val attachments: AttachmentRepository,
    private val accounts: AccountRepository,
    private val now: () -> Instant,
) {
    /**
     * Not cancellable: Back during a save must not leave half of it (Room commits before the cancellation shows),
     * and the save is short.
     */
    suspend fun save(
        form: ExpenseForm,
        zone: TimeZone,
        scan: ScannedReceipt,
        payment: Expense?,
    ): Expense =
        withContext(NonCancellable) {
            // The draft match and the write under one lock: another save cannot confirm the draft in between.
            ExpenseSaver.saveLock.withLock { store(form, zone, scan, payment) }
        }

    private suspend fun store(
        form: ExpenseForm,
        zone: TimeZone,
        scan: ScannedReceipt,
        payment: Expense?,
    ): Expense {
        val amount = requireNotNull(form.money()) { "invalid amount" }
        val occurrence = requireNotNull(form.occurrence(zone)) { "invalid date or time" }
        // Re-read: the draft may have been confirmed or deleted since the form showed it, and the form may have
        // changed since the match was looked up. The link must still hold the matching rule.
        val draft =
            payment
                ?.let { expenses.get(it.id) }
                ?.takeIf { it.source == Source.GOOGLE_PAY && it.status == ExpenseStatus.DRAFT && it.amount == amount }
                ?.takeIf { d ->
                    val printed = occurrence.at ?: return@takeIf false
                    d.occurrence.at?.let { (it - printed).absoluteValue <= MATCH_WINDOW } == true
                }
        val receipt = NewAttachment(scan.jpeg, "image/jpeg", scan.sha256, AttachmentKind.RECEIPT)
        return ExpenseSaver(expenses, attachments, accounts, now).saveLocked(
            form,
            base = draft,
            zone = zone,
            source = Source.SCAN,
            add = listOf(receipt),
            occurrence = draft?.occurrence ?: occurrence,
        )
    }
}
