package app.tillroll.tripexport

import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import kotlinx.datetime.LocalDate

/**
 * An exchange rate: one unit of the source currency in the target currency, with at most 6 decimals, kept as an
 * integer number of millionths so conversion never uses floating point (ADR 0050, 0170).
 */
data class Rate(
    val micros: Long,
) {
    init {
        require(micros in 1..MAX_MICROS) { "rate out of range" }
    }

    /** `1.0423`, with no trailing zeros past two decimals. */
    override fun toString(): String {
        val units = micros / SCALE
        val fraction =
            (micros % SCALE)
                .toString()
                .padStart(6, '0')
                .trimEnd('0')
                .padEnd(2, '0')
        return "$units.$fraction"
    }

    /** The other direction, rounded to millionths: 1 / 1.0423 = 0.959417. */
    fun inverse(): Rate = Rate(((SCALE * SCALE + micros / 2) / micros).coerceIn(1, MAX_MICROS))

    companion object {
        const val SCALE = 1_000_000L

        // 1000 units per unit is far past any EUR/USD rate and keeps the arithmetic in Long (see convert).
        const val MAX_MICROS = 1000 * SCALE

        /** Reads `1.09`, `1,09` (an Italian keyboard) or `1`; null if it is not a positive rate up to 1000. */
        fun parse(text: String): Rate? {
            val match = Regex("""(\d{1,4})(?:[.,](\d{1,6}))?""").matchEntire(text.trim()) ?: return null
            val (units, fraction) = match.destructured
            val micros = units.toLong() * SCALE + fraction.padEnd(6, '0').toLong()
            return if (micros in 1..MAX_MICROS) Rate(micros) else null
        }
    }
}

/** The rate for each (from, to) pair the export needs. The two directions are separate, as on the owner's sheet. */
data class Rates(
    val rates: Map<Pair<Currency, Currency>, Rate>,
)

/**
 * [money] in [to] at [rate], rounded half away from zero to the cent, like a spreadsheet's ROUND. Exact in Long:
 * |minor| <= 2^53 is split at 10^6 so neither product passes 9.2e18.
 */
fun convert(
    money: Money,
    to: Currency,
    rate: Rate,
): Money {
    require(money.currency.minorDigits == to.minorDigits) { "currencies with different minor digits" }
    val abs = if (money.minor < 0) -money.minor else money.minor
    val high = abs / Rate.SCALE
    val low = abs % Rate.SCALE
    val result = high * rate.micros + (low * rate.micros + Rate.SCALE / 2) / Rate.SCALE
    return Money(if (money.minor < 0) -result else result, to)
}

/** One work expense in the export, with what the CSV needs from other tables. */
data class TripRow(
    val expense: Expense,
    val category: String?,
    val account: AccountKind?,
)

data class Selection(
    /** Confirmed work expenses dated in the range, oldest first. */
    val expenses: List<Expense>,
    /** Work drafts dated in the range: left out until confirmed, and counted so the screen can say so. */
    val draftsLeftOut: Int,
)

/**
 * The trip's expenses: confirmed, marked as work (a reimbursement is set) and dated from [from] to [to] inclusive by
 * the date at the place of purchase. No trip entity: the range plus the work flag is the trip (ADR 0170).
 */
fun select(
    expenses: List<Expense>,
    from: LocalDate,
    to: LocalDate,
): Selection {
    val inRange = expenses.filter { it.reimbursement != null && it.occurrence.date in from..to }
    return Selection(
        expenses =
            inRange
                .filter { it.status == ExpenseStatus.CONFIRMED }
                .sortedWith(compareBy({ it.occurrence.date }, { it.occurrence.at ?: it.createdAt }, { it.createdAt })),
        draftsLeftOut = inRange.count { it.status == ExpenseStatus.DRAFT },
    )
}

/** The rates [csv] needs for [rows]: every charged currency into every other amount column's currency. */
fun neededRates(
    template: Template,
    rows: List<TripRow>,
): Set<Pair<Currency, Currency>> =
    rows
        .map { it.expense.amount.currency }
        .distinct()
        .flatMap { from -> template.currencies.filter { it != from }.map { from to it } }
        .toSet()

/**
 * The CSV file (ADR 0170): UTF-8 with a byte order mark so Excel reads `€`, CRLF line ends and RFC 4180 quoting.
 * Amounts are plain numbers with two decimals; a charge in the column's currency is copied, any other is converted
 * at the export rate. The totals row sums the rounded cells, so it always equals the rows above it.
 */
fun csv(
    template: Template,
    rows: List<TripRow>,
    rates: Rates,
): String {
    val missing = neededRates(template, rows) - rates.rates.keys
    require(missing.isEmpty()) { "missing rates: ${missing.joinToString { "${it.first}->${it.second}" }}" }
    val sums = template.columns.map { c -> c.currency?.let { Money.zero(it) } }.toMutableList()
    // Headers come from a template file the user picked: guarded like any other text cell.
    val lines = mutableListOf(template.columns.map { text(it.header) })
    for (row in rows) {
        lines +=
            template.columns.mapIndexed { i, column ->
                when (column.value) {
                    Field.DATE -> {
                        format(row.expense.occurrence.date, template.date)
                    }

                    Field.CATEGORY -> {
                        text(row.category.orEmpty())
                    }

                    Field.MERCHANT -> {
                        text(row.expense.merchant)
                    }

                    Field.NOTE -> {
                        text(row.expense.note)
                    }

                    Field.PAYMENT -> {
                        text(column.label(paymentKey(row.account)))
                    }

                    Field.AMOUNT -> {
                        val to = column.currency!!
                        val amount = row.expense.amount
                        val cell =
                            if (amount.currency ==
                                to
                            ) {
                                amount
                            } else {
                                convert(amount, to, rates.rates.getValue(amount.currency to to))
                            }
                        sums[i] = sums[i]!! + cell
                        cell.toDecimal()
                    }
                }
            }
    }
    if (template.totals) lines += sums.map { it?.toDecimal().orEmpty() }
    return "\uFEFF" + lines.joinToString("") { line -> line.joinToString(",") { quote(it) } + "\r\n" }
}

private fun Column.label(key: PaymentKey): String =
    labels[key] ?: if (key == PaymentKey.NONE) "" else key.name.lowercase()

// A cell starting with = + - @ is run as a formula by Excel and Sheets; text cells get a leading apostrophe.
private fun text(value: String): String = if (value.isNotEmpty() && value[0] in "=+-@\t\r") "'$value" else value

private fun quote(cell: String): String =
    if (cell.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) {
        "\"" +
            cell.replace(
                "\"",
                "\"\"",
            ) + "\""
    } else {
        cell
    }

private val MONTHS =
    listOf(
        "January",
        "February",
        "March",
        "April",
        "May",
        "June",
        "July",
        "August",
        "September",
        "October",
        "November",
        "December",
    )

fun format(
    date: LocalDate,
    style: DateStyle,
): String {
    val d = date.day.toString().padStart(2, '0')
    val m =
        date.month.ordinal
            .plus(1)
            .toString()
            .padStart(2, '0')
    return when (style) {
        DateStyle.ISO -> date.toString()
        DateStyle.LONG_EN -> "${MONTHS[date.month.ordinal]} ${date.day}, ${date.year}"
        DateStyle.DMY -> "$d/$m/${date.year}"
        DateStyle.MDY -> "$m/$d/${date.year}"
    }
}

/** One file in the receipts zip. [name] has no extension: images become `.jpg` when shrunk, PDFs stay `.pdf`. */
data class ReceiptFile(
    val attachment: Attachment,
    val name: String,
) {
    val isImage: Boolean get() = attachment.mimeType.startsWith("image/")
}

/**
 * Zip names for every attachment of [rows], in row order: the template's pattern, e.g. `2026-03-05_food`, with
 * `_2`, `_3` on clashes. Clashes are found ignoring case, as on the file systems a zip is unpacked to.
 */
fun receiptNames(
    template: Template,
    rows: List<Pair<TripRow, List<Attachment>>>,
): List<ReceiptFile> {
    val used = mutableSetOf<String>()
    return rows.flatMap { (row, attachments) ->
        val base =
            template.receipts
                .replace(
                    "{date}",
                    row.expense.occurrence.date
                        .toString(),
                ).replace("{category}", slug(row.category))
                .let(::fitName)
        attachments.sortedBy { it.addedAt }.map { attachment ->
            val ext = if (attachment.mimeType.startsWith("image/")) "jpg" else attachment.extension
            var name = base
            var n = 1
            while (!used.add("$name.$ext".lowercase())) name = "${base}_${++n}"
            ReceiptFile(attachment, name)
        }
    }
}

// File systems cap a name at 255 bytes (ext4, APFS); 200 leaves room for "_99.jpg".
private const val MAX_NAME_BYTES = 200

/** [name] cut, by whole characters, to at most [MAX_NAME_BYTES] UTF-8 bytes. */
internal fun fitName(name: String): String {
    var end = name.length
    while (name.substring(0, end).encodeToByteArray().size > MAX_NAME_BYTES) end--
    // Never split a surrogate pair.
    if (end in 1 until name.length && name[end - 1].isHighSurrogate()) end--
    return name.substring(0, end)
}

/** A category name as a file-name part: lower case, letters and digits, other runs as one `-`. */
internal fun slug(category: String?): String =
    category
        .orEmpty()
        .lowercase()
        .map { if (it.isLetterOrDigit()) it else '-' }
        .joinToString("")
        .split('-')
        .filter { it.isNotEmpty() }
        .joinToString("-")
        .take(60)
        .trimEnd('-')
        .ifEmpty { "uncategorised" }

/** A typed date: `2026-03-02`, `2026/03/02` or `20260302` (a number keyboard has no dash on every phone). */
fun parseDate(text: String): LocalDate? {
    val m = Regex("""(\d{4})\D?(\d{2})\D?(\d{2})""").matchEntire(text.trim()) ?: return null
    val (y, mo, d) = m.destructured
    return runCatching { LocalDate(y.toInt(), mo.toInt(), d.toInt()) }.getOrNull()?.takeIf { it.year in 1900..9999 }
}
