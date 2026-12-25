package app.tillroll.shared.expense

import app.tillroll.shared.domain.AccountId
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
import app.tillroll.shared.domain.newId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * The expense form as the user edits it, shared by manual add, edit, Google Pay draft confirm and scan confirm
 * (ADR 0160). Fields are text, so a half-typed value is kept as typed; the typed values become domain types only
 * through the functions below, which return null when a field is not valid.
 */
data class ExpenseForm(
    /** What was charged, in [currency]. */
    val amount: String,
    val currency: Currency,
    /** `YYYY-MM-DD`, the date at the place of purchase. */
    val date: String,
    /** `HH:MM`, or empty when unknown. */
    val time: String,
    val merchant: String,
    /** Last day to return the item, `YYYY-MM-DD` or empty (reminders, ADR 0130). */
    val returnBy: String = "",
    /** Last day of the warranty, `YYYY-MM-DD` or empty. */
    val warrantyUntil: String = "",
    /** The same payment as billed in another currency (the card's EUR for a USD charge), or empty. */
    val converted: String = "",
    val convertedCurrency: Currency = otherThan(currency),
    val categoryId: CategoryId? = null,
    /**
     * The user picked [categoryId] (or kept an expense's stored one). While false, a suggestion may replace it; the
     * suggestion is shown in the field before any save, so a saved category is always one the user saw (ADR 0100).
     */
    val categoryChosen: Boolean = false,
    val note: String = "",
    /** A work expense to be paid back: saved as a non-null [Expense.reimbursement]. */
    val work: Boolean = false,
    val reimbursementStatus: ReimbursementStatus = ReimbursementStatus.TO_CLAIM,
    /** Paid in cash; otherwise by card (the export's payment column, ADR 0160). */
    val cash: Boolean = false,
) {
    /** The amount, also as typed on an Italian keyboard (`23,45`). Zero is refused; a refund is negative. */
    fun money(): Money? = money(amount, currency)

    /** The converted amount; null when empty or not valid (see [convertedValid]). */
    fun convertedMoney(): Money? = money(converted, convertedCurrency)

    fun localDate(): LocalDate? = date(date)

    fun returnByDate(): LocalDate? = date(returnBy)

    fun warrantyDate(): LocalDate? = date(warrantyUntil)

    /** `15:32`, `9:05`, `15.32` or `1532` (the number keyboard has no colon); minutes only, no seconds. */
    fun localTime(): LocalTime? {
        val m = Regex("""(\d{1,2})[:.]?(\d{2})""").matchEntire(time.trim()) ?: return null
        val (h, min) = m.destructured
        return if (h.toInt() in 0..23 && min.toInt() in 0..59) LocalTime(h.toInt(), min.toInt()) else null
    }

    val timeValid: Boolean get() = time.isBlank() || localTime() != null
    val merchantValid: Boolean get() = merchant.isNotBlank()
    val returnByValid: Boolean get() = returnBy.isBlank() || returnByDate() != null
    val warrantyValid: Boolean get() = warrantyUntil.isBlank() || warrantyDate() != null

    /**
     * Empty, or a non-zero amount in a currency other than the charged one (the domain refuses the same currency),
     * with the charged amount's sign: a refund is converted back as a refund.
     */
    val convertedValid: Boolean
        get() {
            if (converted.isBlank()) return true
            val c = convertedMoney() ?: return false
            val a = money()
            return convertedCurrency != currency && (a == null || (a.minor < 0) == (c.minor < 0))
        }

    val isValid: Boolean
        get() =
            money() != null &&
                localDate() != null &&
                timeValid &&
                merchantValid &&
                returnByValid &&
                warrantyValid &&
                convertedValid

    /** Switches the charged currency; the converted one moves away from it so the two never match. */
    fun withCurrency(new: Currency): ExpenseForm =
        copy(currency = new, convertedCurrency = if (convertedCurrency == new) otherThan(new) else convertedCurrency)

    /**
     * When and where: the date and time in [zone] (ADR 0050). Null when the date or time is not valid, or the
     * instant falls outside the domain's years (1 January 1900, 00:30 in Rome).
     */
    fun occurrence(zone: TimeZone): Occurrence? {
        val date = localDate()?.takeIf { timeValid } ?: return null
        return runCatching { Occurrence.of(date, localTime(), zone) }.getOrNull()
    }

    /**
     * This form as [base] edited, or as a new expense of [source] when [base] is null. Saving always confirms: a
     * Google Pay draft opened in the form is confirmed by saving it. [base] keeps its id, source, reference,
     * creation time and reimbursed amount; [occurrence] is the caller's (see [ExpenseSaver]).
     */
    fun toExpense(
        base: Expense?,
        occurrence: Occurrence,
        accountId: AccountId?,
        source: Source,
        now: Instant,
    ): Expense {
        val amount = requireNotNull(money()) { "invalid amount" }
        require(merchantValid) { "blank shop" }
        require(returnByValid && warrantyValid) { "invalid return or warranty date" }
        require(convertedValid) { "invalid converted amount" }
        val reimbursement =
            if (work) Reimbursement(reimbursementStatus, base?.reimbursement?.reimbursed) else null
        return Expense(
            id = base?.id ?: ExpenseId(newId()),
            amount = amount,
            converted = convertedMoney(),
            occurrence = occurrence,
            merchant = merchant.trim(),
            categoryId = categoryId,
            accountId = accountId,
            source = base?.source ?: source,
            sourceRef = base?.sourceRef,
            status = ExpenseStatus.CONFIRMED,
            note = note.trim(),
            reimbursement = reimbursement,
            returnBy = returnByDate(),
            warrantyUntil = warrantyDate(),
            createdAt = base?.createdAt ?: now,
            updatedAt = maxOf(now, base?.updatedAt ?: now),
        )
    }

    companion object {
        /** An empty form for a new expense dated [today]. */
        fun new(
            today: LocalDate,
            currency: Currency = Currency.EUR,
        ) = ExpenseForm(amount = "", currency = currency, date = today.toString(), time = "", merchant = "")

        /**
         * The form showing a stored expense. A draft's category is a guess (none today, ADR 0100), so it stays open
         * to suggestions; a confirmed expense's category, even none, is the user's choice. [cash] comes from the
         * expense's account.
         */
        fun of(
            expense: Expense,
            cash: Boolean,
        ): ExpenseForm {
            val at = expense.occurrence.at?.toLocalDateTime(expense.occurrence.zone)
            val converted = expense.converted
            return ExpenseForm(
                amount = expense.amount.toDecimal(),
                currency = expense.amount.currency,
                date = expense.occurrence.date.toString(),
                time = at?.time?.let { "${pad(it.hour)}:${pad(it.minute)}" } ?: "",
                merchant = expense.merchant,
                returnBy = expense.returnBy?.toString() ?: "",
                warrantyUntil = expense.warrantyUntil?.toString() ?: "",
                converted = converted?.toDecimal() ?: "",
                convertedCurrency = converted?.currency ?: otherThan(expense.amount.currency),
                categoryId = expense.categoryId,
                categoryChosen = expense.status == ExpenseStatus.CONFIRMED || expense.categoryId != null,
                note = expense.note,
                work = expense.reimbursement != null,
                reimbursementStatus = expense.reimbursement?.status ?: ReimbursementStatus.TO_CLAIM,
                cash = cash,
            )
        }
    }
}

// ponytail: two currencies today (ADR 0013), so "the other one" is unique; a third makes this a picker.
private fun otherThan(currency: Currency) = Currency.entries.first { it != currency }

private fun pad(n: Int) = n.toString().padStart(2, '0')

private fun money(
    text: String,
    currency: Currency,
): Money? =
    runCatching { Money.parse(text.trim().replace(',', '.'), currency) }
        .getOrNull()
        ?.takeIf { it.minor != 0L }

// YYYYMMDD too: the number keyboard has no hyphen.
private val compactDate = Regex("""(\d{4})(\d{2})(\d{2})""")

private fun date(text: String): LocalDate? {
    val t = text.trim().let { compactDate.matchEntire(it)?.destructured?.let { (y, m, d) -> "$y-$m-$d" } ?: it }
    return runCatching { LocalDate.parse(t) }.getOrNull()?.takeIf { it.year in 1900..9999 }
}
