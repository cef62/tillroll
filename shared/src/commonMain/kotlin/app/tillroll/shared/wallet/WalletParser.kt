package app.tillroll.shared.wallet

/**
 * A payment read from a Google Wallet notification. Amount in integer minor units (cents), ISO 4217 currency;
 * negative for a refund.
 */
data class WalletPayment(
    val amountMinor: Long,
    val currency: String,
    val merchant: String,
)

/**
 * Draft parser (spike 1A, ADR 0030). Takes the first currency amount in the notification body (or the title, when the
 * body has none); the other field is the merchant. Handles Italian ("12,34 €", "1.234,56 €") and US ("$12.34",
 * "$1,234.56") number formats. Returns null when the notification is not a payment.
 */
object WalletParser {
    // Symbol or code before or after the number. US$ before $ so the longer token wins.
    private const val CUR = """(€|EUR|US\$|USD|\$)"""
    private const val NUM = """(\d{1,3}(?:[., ]\d{3})+(?:[.,]\d{1,2})?|\d+(?:[.,]\d{1,2})?)"""
    private const val SIGN = """([-−]?)"""
    private val before = Regex("""(?<![\p{L}\d])$SIGN$CUR ?$NUM(?![\d.,]\d)""")

    private val after = Regex("""(?<![\d.,])$SIGN$NUM ?$CUR(?!\p{L})""")

    // An integer, then a currency, then a decimal amount: the currency belongs to the decimal amount ("1234 €4,50" is
    // 4,50, not the card's 1234). A decimal amount keeps its currency ("4,50 € 12.12.2026" is 4,50).
    private val integerThenDecimal = Regex("""(?<![\d.,])[-−]?\d+ ?$CUR ?[-−]?\d[\d., ]*[.,]\d{1,2}(?!\d)""")

    private val currencies = mapOf("€" to "EUR", "EUR" to "EUR", "$" to "USD", "US$" to "USD", "USD" to "USD")

    // Locale formatters put no-break spaces (U+00A0, U+202F) between digits and around the symbol; `\s` misses them.
    private fun normalise(s: String?) =
        s
            .orEmpty()
            .replace('\u00A0', ' ')
            .replace('\u202F', ' ')
            .trim()

    fun parse(
        title: String?,
        text: String?,
    ): WalletPayment? {
        val t = normalise(title)
        val b = normalise(text)
        amount(b)?.let { (minor, cur) -> if (t.isNotEmpty()) return WalletPayment(minor, cur, t) }
        // Amount in the title ("€7.20 at Shop"): the rest of the title, else the body, is the merchant.
        val m = firstMatch(t) ?: return null
        val rest = merchant(t.removeRange(m.range)) ?: merchant(b) ?: return null
        return toPayment(m)?.let { (minor, cur) -> WalletPayment(minor, cur, rest) }
    }

    private fun firstMatch(s: String) =
        listOfNotNull(
            before.find(s),
            after.findAll(s).firstOrNull { integerThenDecimal.matchesAt(s, it.range.first).not() },
        ).minByOrNull { it.range.first }

    private fun amount(s: String) = firstMatch(s)?.let(::toPayment)

    private fun toPayment(m: MatchResult): Pair<Long, String>? {
        val g = m.groupValues
        // `before` captures (sign, currency, number), `after` captures (sign, number, currency).
        val (cur, num) = if (g[2] in currencies) g[2] to g[3] else g[3] to g[2]
        val minor = toMinor(num) ?: return null
        return (if (g[1].isEmpty()) minor else -minor) to currencies.getValue(cur)
    }

    private fun merchant(s: String) =
        s
            .trim()
            .removePrefix("at ")
            .removePrefix("presso ")
            .trim()
            .ifEmpty { null }

    /** "1.234,56", "1,234.56", "12", "12,5" → minor units. A separator followed by 1 or 2 final digits is decimal. */
    internal fun toMinor(raw: String): Long? {
        val s = raw.replace(" ", "")
        val sep = s.indexOfLast { it == '.' || it == ',' }
        val decimals = if (sep >= 0 && s.length - sep - 1 in 1..2) s.length - sep - 1 else 0
        val value = s.filter(Char::isDigit).toLongOrNull() ?: return null
        return when (decimals) {
            2 -> value
            1 -> value * 10
            else -> value * 100
        }
    }
}
