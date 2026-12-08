package app.tillroll.shared.wallet

/** A payment read from a Google Wallet notification. Amount in integer minor units (cents), ISO 4217 currency. */
data class WalletPayment(
    val amountMinor: Long,
    val currency: String,
    val merchant: String,
)

/**
 * Draft parser (spike 1A, ADR 0030). Finds one currency amount in the notification title or text; the other field is
 * the merchant. Handles Italian ("12,34 €", "1.234,56 €") and US ("$12.34", "$1,234.56") number formats.
 * Returns null when the notification is not a payment.
 */
object WalletParser {
    // Symbol or code before or after the number. US$ before $ so the longer token wins.
    private const val CUR = """(€|EUR|US\$|USD|\$)"""
    private const val NUM = """(\d{1,3}(?:[.,\u00A0 ]\d{3})*(?:[.,]\d{2})?|\d+(?:[.,]\d{2})?)"""
    private val before = Regex("""(?<![\p{L}\d])-?$CUR\s?$NUM(?!\d)""")
    private val after = Regex("""(?<![\d.,])-?$NUM\s?$CUR(?![\p{L}])""")

    private val currencies = mapOf("€" to "EUR", "EUR" to "EUR", "$" to "USD", "US$" to "USD", "USD" to "USD")

    fun parse(
        title: String?,
        text: String?,
    ): WalletPayment? {
        val t = title.orEmpty().trim()
        val b = text.orEmpty().trim()
        amount(b)?.let { (minor, cur) -> if (t.isNotEmpty()) return WalletPayment(minor, cur, t) }
        amount(t)?.let { (minor, cur) -> merchant(b)?.let { return WalletPayment(minor, cur, it) } }
        return null
    }

    private fun amount(s: String): Pair<Long, String>? {
        val (num, cur) =
            before.find(s)?.let { it.groupValues[2] to it.groupValues[1] }
                ?: after.find(s)?.let { it.groupValues[1] to it.groupValues[2] }
                ?: return null
        return toMinor(num)?.let { it to currencies.getValue(cur) }
    }

    // The text after an amount in the title ("€12.34 at Shop") is the merchant; drop the leading preposition.
    private fun merchant(s: String) =
        s
            .removePrefix("at ")
            .removePrefix("presso ")
            .trim()
            .ifEmpty { null }

    /** "1.234,56" or "1,234.56" or "12" → minor units. A separator followed by exactly 2 final digits is decimal. */
    internal fun toMinor(raw: String): Long? {
        val s = raw.replace('\u00A0', ' ').replace(" ", "")
        val decimal = s.length >= 3 && s[s.length - 3] in ".,"
        val digits = s.filter(Char::isDigit)
        val value = digits.toLongOrNull() ?: return null
        return if (decimal) value else value * 100
    }
}
