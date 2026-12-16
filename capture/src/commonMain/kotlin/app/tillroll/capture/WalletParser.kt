package app.tillroll.capture

import app.tillroll.shared.domain.Money

/** A payment read from a Wallet notification. [card] is the card nickname when the template has one. */
data class WalletPayment(
    val amount: Money,
    val merchant: String,
    val card: String?,
)

/**
 * Reads a Wallet notification's title and text with [rules] (ADR 0080). The first template whose title and text
 * match, and whose `amount` group holds a currency amount, wins; null when none does (not a payment).
 *
 * Amounts: the first amount with a currency symbol or code before or after the number, Italian ("1.234,56 €") or US
 * ("$1,234.56") separators, the no-break spaces of locale formatting, sign kept for refunds (spike 1A, ADR 0030).
 */
class WalletParser(
    private val rules: WalletRules,
) {
    // Longest token first, so "US$" wins over "$".
    private val cur =
        rules.currencies.keys
            .sortedByDescending {
                it.length
            }.joinToString("|", "(", ")") { Regex.escape(it) }
    private val before = Regex("""(?<![\p{L}\d])$SIGN$cur ?$NUM(?![\d.,]\d)""")
    private val after = Regex("""(?<![\d.,])$SIGN$NUM ?$cur(?!\p{L})""")

    // An integer, then a currency, then a decimal amount: the currency belongs to the decimal amount ("1234 €4,50" is
    // 4,50, not the card's 1234). A decimal amount keeps its currency ("4,50 € 12.12.2026" is 4,50).
    // An integer before a symbol that is attached to another number is a card or route number too ("Visa 1234 €5" is
    // 5); with a space after the symbol it stays the amount ("12 € 3 articoli" is 12).
    private val integerThenDecimal =
        Regex("""(?<![\d.,])[-−]?\d+ ?$cur(?: ?[-−]?\d[\d., ]*[.,]\d{1,2}(?!\d)|[-−]?\d)""")

    fun parse(
        title: String?,
        text: String?,
    ): WalletPayment? {
        val t = normalise(title)
        val b = normalise(text)
        for (template in rules.templates) {
            val tm = template.titleRegex.matchEntire(t) ?: continue
            val bm = template.textRegex.matchEntire(b) ?: continue
            val amount = (tm.group("amount") ?: bm.group("amount"))?.let(::amount) ?: continue
            val merchant = (tm.group("merchant") ?: bm.group("merchant"))?.trim()?.ifEmpty { null } ?: continue
            val card = (tm.group("card") ?: bm.group("card"))?.trim()?.ifEmpty { null }
            return WalletPayment(amount, merchant, card)
        }
        return null
    }

    /** The first currency amount in [s], or null. */
    internal fun amount(s: String): Money? {
        val m =
            listOfNotNull(
                before.find(s),
                after.findAll(s).firstOrNull { !integerThenDecimal.matchesAt(s, it.range.first) },
            ).minByOrNull { it.range.first } ?: return null
        val g = m.groupValues
        // `before` captures (sign, currency, number), `after` captures (sign, number, currency).
        val (token, num) = if (g[2] in rules.currencies) g[2] to g[3] else g[3] to g[2]
        val minor = toMinor(num) ?: return null
        if (minor > Money.MAX_MINOR) return null
        return Money(if (g[1].isEmpty()) minor else -minor, rules.currencies.getValue(token))
    }

    private companion object {
        const val NUM = """(\d{1,3}(?:[., ]\d{3})+(?:[.,]\d{1,2})?|\d+(?:[.,]\d{1,2})?)"""
        const val SIGN = """([-−]?)"""

        // Locale formatters put no-break spaces (U+00A0, U+202F) between digits and around the symbol; `\s` misses
        // them. Line breaks become spaces so a wrapped text still matches a one-line template.
        fun normalise(s: String?) =
            s
                .orEmpty()
                .replace('\u00A0', ' ')
                .replace('\u202F', ' ')
                .replace('\n', ' ')
                .replace('\r', ' ')
                .trim()

        /** A named group's text, or null when the pattern has no such group or it did not take part. */
        fun MatchResult.group(name: String): String? = runCatching { groups[name]?.value }.getOrNull()

        /** "1.234,56", "1,234.56", "12", "12,5" → minor units. A separator followed by 1 or 2 final digits is decimal. */
        fun toMinor(raw: String): Long? {
            val s = raw.replace(" ", "")
            val sep = s.indexOfLast { it == '.' || it == ',' }
            val decimals = if (sep >= 0 && s.length - sep - 1 in 1..2) s.length - sep - 1 else 0
            val value = s.filter(Char::isDigit).toLongOrNull() ?: return null
            if (value > Long.MAX_VALUE / 100) return null
            return when (decimals) {
                2 -> value
                1 -> value * 10
                else -> value * 100
            }
        }
    }
}
