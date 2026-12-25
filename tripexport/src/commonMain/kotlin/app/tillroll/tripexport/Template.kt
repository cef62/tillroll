package app.tillroll.tripexport

import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.Currency
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A trip export template (ADR 0170): the CSV columns, their header text, the date style and the receipt file names.
 * Templates are JSON files; the app ships [Templates.EXPENSE_CLAIM] and the user adds more by picking a file.
 */
@Serializable
data class Template(
    val format: Int,
    val name: String,
    val date: DateStyle = DateStyle.ISO,
    val columns: List<Column>,
    /** A last row with the sum of every amount column, other cells empty. */
    val totals: Boolean = true,
    /** Receipt file name in the zip, without extension: `{date}` (yyyy-mm-dd) and `{category}` are replaced. */
    val receipts: String = "{date}_{category}",
) {
    /** The currencies of the amount columns, in column order. */
    val currencies: List<Currency> get() = columns.mapNotNull { it.currency }.distinct()
}

@Serializable
data class Column(
    val header: String,
    val value: Field,
    /** For [Field.AMOUNT]: the column's currency. A charge in another currency is converted at the export rate. */
    val currency: Currency? = null,
    /** For [Field.PAYMENT]: text per account kind; `NONE` is an expense with no account. */
    val labels: Map<PaymentKey, String> = emptyMap(),
)

@Serializable
enum class Field {
    @SerialName("date")
    DATE,

    @SerialName("category")
    CATEGORY,

    @SerialName("amount")
    AMOUNT,

    @SerialName("payment")
    PAYMENT,

    @SerialName("merchant")
    MERCHANT,

    @SerialName("note")
    NOTE,
}

@Serializable
enum class PaymentKey { CARD, CASH, BANK, OTHER, NONE }

/** Date styles a template may name; English month names only, as the employer forms seen so far use. */
@Serializable
enum class DateStyle {
    /** 2026-03-05 */
    @SerialName("iso")
    ISO,

    /** March 5, 2026 */
    @SerialName("long-en")
    LONG_EN,

    /** 05/03/2026 */
    @SerialName("dd/mm/yyyy")
    DMY,

    /** 03/05/2026 */
    @SerialName("mm/dd/yyyy")
    MDY,
}

class TemplateException(
    message: String,
) : Exception(message)

object Templates {
    const val FORMAT = 1

    private val json = Json { ignoreUnknownKeys = false }

    /**
     * Reads and checks a template file. Throws [TemplateException] with a message fit for the user; the message never
     * quotes the file, which may not be a template at all.
     */
    fun parse(text: String): Template {
        // SerializationException is an IllegalArgumentException, as are the enum and init checks it runs.
        val template =
            try {
                json.decodeFromString(Template.serializer(), text)
            } catch (_: IllegalArgumentException) {
                throw TemplateException("Not a trip export template: the file is not valid template JSON")
            }
        check(template)
        return template
    }

    private fun check(t: Template) {
        fun fail(reason: String): Nothing = throw TemplateException(reason)
        if (t.format != FORMAT) fail("Template format ${t.format} is not supported (this app reads format $FORMAT)")
        if (t.name.isBlank()) fail("The template has no name")
        if (t.columns.isEmpty()) fail("The template has no columns")
        // Columns are named by number, never by header: a message must not quote the file.
        t.columns.forEachIndexed { i, c ->
            if (c.value == Field.AMOUNT && c.currency == null) fail("Amount column ${i + 1} has no currency")
            if (c.value != Field.AMOUNT && c.currency != null) fail("Column ${i + 1} has a currency but no amount")
        }
        if (t.currencies.isEmpty()) fail("The template has no amount column")
        val placeholders = Regex("""\{(\w*)}""").findAll(t.receipts).map { it.groupValues[1] }.toList()
        val names = placeholders.toSet()
        if (!names.all { it == "date" || it == "category" }) fail("Receipt names may use only {date} and {category}")
        if (placeholders.size != names.size) fail("Receipt names may use {date} and {category} once each")
        // Letters, digits, space, dot, dash and underscore only: safe on every file system a zip is unpacked to.
        val literal = t.receipts.replace("{date}", "").replace("{category}", "")
        val literalOk = Regex("[A-Za-z0-9 ._-]{0,100}").matches(literal)
        if (!names.contains("date") || !literalOk || t.receipts.startsWith(".")) {
            fail(
                "Receipt names need {date} and may add up to 100 letters, digits, spaces, dots, dashes and underscores",
            )
        }
    }

    private val pretty = Json { prettyPrint = true }

    /** Template names compare trimmed and ignoring case, so a near-copy cannot pose as another template. */
    fun sameName(
        a: String,
        b: String,
    ): Boolean = nameKey(a) == nameKey(b)

    /** The one normalisation behind [sameName] and the stored file's name, so the two always agree. */
    fun nameKey(name: String): String = name.trim().lowercase()

    fun encode(template: Template): String = pretty.encodeToString(Template.serializer(), template)

    /** Template 1: the columns of the owner's employer claim sheet (date, reason, $ and €, payment form, totals). */
    val EXPENSE_CLAIM =
        Template(
            format = FORMAT,
            name = "Expense claim (USD and EUR)",
            date = DateStyle.LONG_EN,
            columns =
                listOf(
                    Column("expense date", Field.DATE),
                    Column("expense reason", Field.CATEGORY),
                    Column("amount $", Field.AMOUNT, Currency.USD),
                    Column("amount €", Field.AMOUNT, Currency.EUR),
                    Column(
                        "payment form (cash, cc, …)",
                        Field.PAYMENT,
                        labels =
                            mapOf(
                                PaymentKey.CARD to "card",
                                PaymentKey.CASH to "cash",
                                PaymentKey.BANK to "bank transfer",
                                PaymentKey.OTHER to "other",
                                PaymentKey.NONE to "card",
                            ),
                    ),
                ),
        )
}

/** The payment column's key for an account kind; no account counts as [PaymentKey.NONE]. */
internal fun paymentKey(kind: AccountKind?): PaymentKey =
    when (kind) {
        AccountKind.CARD -> PaymentKey.CARD
        AccountKind.CASH -> PaymentKey.CASH
        AccountKind.BANK -> PaymentKey.BANK
        AccountKind.OTHER -> PaymentKey.OTHER
        null -> PaymentKey.NONE
    }
