package app.tillroll.scan

import app.tillroll.scan.receipt.Country
import app.tillroll.scan.receipt.OcrReceipt
import app.tillroll.scan.receipt.ParsedReceipt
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
import app.tillroll.shared.domain.Source
import app.tillroll.shared.domain.newId
import app.tillroll.shared.domain.toMillis
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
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
 * The confirm form as the user edits it. Fields are text, so a half-typed value is kept as typed; the typed
 * values become domain types only through the functions below, which return null when a field is not valid.
 */
data class ScanForm(
    val amount: String,
    val currency: Currency,
    /** `YYYY-MM-DD`. */
    val date: String,
    /** `HH:MM`, or empty when the receipt prints no time. */
    val time: String,
    val shop: String,
    /** Last day to return the item, `YYYY-MM-DD` or empty (reminders: step 2F). */
    val returnBy: String = "",
    /** Last day of the warranty, `YYYY-MM-DD` or empty (reminders: step 2F). */
    val warrantyUntil: String = "",
) {
    /** The amount, also as typed on an Italian keyboard (`23,45`). Zero is refused; a refund is negative. */
    fun money(): Money? =
        runCatching { Money.parse(amount.trim().replace(',', '.'), currency) }
            .getOrNull()
            ?.takeIf { it.minor != 0L }

    fun localDate(): LocalDate? = date(date)

    fun returnByDate(): LocalDate? = date(returnBy)

    fun warrantyDate(): LocalDate? = date(warrantyUntil)

    private fun date(text: String) =
        runCatching { LocalDate.parse(text.trim()) }.getOrNull()?.takeIf {
            it.year in
                1900..9999
        }

    /** `15:32`, `9:05`, `15.32` or `1532` (the number keyboard has no colon); minutes only, no seconds. */
    fun localTime(): LocalTime? {
        val m = Regex("""(\d{1,2})[:.]?(\d{2})""").matchEntire(time.trim()) ?: return null
        val (h, min) = m.destructured
        return if (h.toInt() in 0..23 && min.toInt() in 0..59) LocalTime(h.toInt(), min.toInt()) else null
    }

    val timeValid: Boolean get() = time.isBlank() || localTime() != null
    val shopValid: Boolean get() = shop.isNotBlank()
    val returnByValid: Boolean get() = returnBy.isBlank() || returnByDate() != null
    val warrantyValid: Boolean get() = warrantyUntil.isBlank() || warrantyDate() != null
    val isValid: Boolean
        get() = money() != null && localDate() != null && timeValid && shopValid && returnByValid && warrantyValid

    /**
     * When and where: the printed date and time in [zone], the phone's zone at scan time (ADR 0050). Null when the
     * date or time is not valid, or the instant falls outside the domain's years (1 January 1900, 00:30 in Rome).
     */
    fun occurrence(zone: TimeZone): Occurrence? {
        val date = localDate()?.takeIf { timeValid } ?: return null
        return runCatching { Occurrence.of(date, localTime(), zone) }.getOrNull()
    }

    companion object {
        /** Pre-fills the form from the parser; a field the parser did not find is left for the user. */
        fun from(
            parsed: ParsedReceipt,
            today: LocalDate,
        ): ScanForm {
            val currency = if (parsed.country.value == Country.US) Currency.USD else Currency.EUR
            return ScanForm(
                amount = parsed.total.value?.let { Money(it, currency).toDecimal() } ?: "",
                currency = currency,
                // No date read: today, the most likely date of a receipt scanned right after paying.
                date = (parsed.date.value?.let { LocalDate(it.year, it.month, it.day) } ?: today).toString(),
                time = parsed.time.value?.toString() ?: "",
                shop = parsed.shop.value?.trim() ?: "",
            )
        }
    }
}

/**
 * Saves a confirmed scan: a new [Source.SCAN] expense, or, when [payment] is given, that Google Pay draft confirmed
 * with the receipt attached (it keeps its source, reference, account and exact instant, ADR 0050). Either both the
 * expense and its attachment are stored or, on failure, neither change stays.
 */
class ScanSaver(
    private val expenses: ExpenseRepository,
    private val attachments: AttachmentRepository,
    /** The category to give an expense that has none, from its shop name (step 2C's learner in the app). */
    private val suggestCategory: suspend (merchant: String) -> CategoryId? = { null },
    private val now: () -> Instant,
) {
    /**
     * Not cancellable: Back during a save must not leave half of it (Room commits before the cancellation shows),
     * and the save is short.
     */
    suspend fun save(
        form: ScanForm,
        zone: TimeZone,
        scan: ScannedReceipt,
        payment: Expense?,
    ): ExpenseId = withContext(NonCancellable) { store(form, zone, scan, payment) }

    private suspend fun store(
        form: ScanForm,
        zone: TimeZone,
        scan: ScannedReceipt,
        payment: Expense?,
    ): ExpenseId {
        val amount = requireNotNull(form.money()) { "invalid amount" }
        val occurrence = requireNotNull(form.occurrence(zone)) { "invalid date or time" }
        require(form.shopValid) { "blank shop" }
        require(form.returnByValid && form.warrantyValid) { "invalid return or warranty date" }
        val time = now().toMillis()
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
        if (draft != null) {
            val confirmed =
                draft.copy(
                    merchant = form.shop.trim(),
                    categoryId = draft.categoryId ?: suggestCategory(form.shop.trim()),
                    status = ExpenseStatus.CONFIRMED,
                    returnBy = form.returnByDate(),
                    warrantyUntil = form.warrantyDate(),
                    updatedAt = maxOf(time, draft.updatedAt),
                )
            val attachment = receipt(draft.id, scan, time)
            attachments.add(attachment, scan.jpeg)
            undoOnFailure({ attachments.delete(attachment.id) }) { expenses.upsert(confirmed) }
            return draft.id
        }
        val expense =
            Expense(
                id = ExpenseId(newId()),
                amount = amount,
                converted = null,
                occurrence = occurrence,
                merchant = form.shop.trim(),
                categoryId = suggestCategory(form.shop.trim()),
                accountId = null,
                source = Source.SCAN,
                sourceRef = null,
                status = ExpenseStatus.CONFIRMED,
                note = "",
                reimbursement = null,
                returnBy = form.returnByDate(),
                warrantyUntil = form.warrantyDate(),
                createdAt = time,
                updatedAt = time,
            )
        expenses.upsert(expense)
        undoOnFailure({ expenses.delete(expense.id) }) { attachments.add(receipt(expense.id, scan, time), scan.jpeg) }
        return expense.id
    }

    private fun receipt(
        expenseId: ExpenseId,
        scan: ScannedReceipt,
        at: Instant,
    ) = Attachment(
        id = AttachmentId(newId()),
        expenseId = expenseId,
        kind = AttachmentKind.RECEIPT,
        mimeType = "image/jpeg",
        sizeBytes = scan.jpeg.size.toLong(),
        sha256 = scan.sha256,
        addedAt = at,
    )

    /** Runs [step]; if it fails, runs [undo] and rethrows the original failure. */
    private suspend fun undoOnFailure(
        undo: suspend () -> Unit,
        step: suspend () -> Unit,
    ) {
        try {
            step()
        } catch (e: Throwable) {
            runCatching { undo() }.exceptionOrNull()?.let(e::addSuppressed)
            throw e
        }
    }
}
