package app.tillroll.shared.wallet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// Fixtures are SYNTHETIC until the 7-day log lands; then anonymised real notifications replace them (ADR 0030).
// Merchant names and card digits here are invented.
class WalletParserTest {
    private val payments =
        listOf(
            Triple("Bar Centrale", "4,50 € con Visa •••• 1234", WalletPayment(450, "EUR", "Bar Centrale")),
            Triple("Coop", "1.234,56 € con Mastercard •••• 9876", WalletPayment(123456, "EUR", "Coop")),
            Triple("Farmacia", "€ 12,00", WalletPayment(1200, "EUR", "Farmacia")),
            Triple("Corner Deli", "$12.34 with Visa •••• 1234", WalletPayment(1234, "USD", "Corner Deli")),
            Triple("Gas Station 42", "US$1,234.56 with Amex", WalletPayment(123456, "USD", "Gas Station 42")),
            Triple("Taxi", "Paid 30 USD", WalletPayment(3000, "USD", "Taxi")),
            Triple("€7.20", "at Museum Shop", WalletPayment(720, "EUR", "Museum Shop")),
            Triple("Caffè", "1\u00A0234,00 €", WalletPayment(123400, "EUR", "Caffè")),
        )

    @Test
    fun parsesEveryPaymentFixture() {
        payments.forEach { (title, text, want) ->
            assertEquals(want, WalletParser.parse(title, text), "$title | $text")
        }
    }

    @Test
    fun ignoresNonPayments() {
        assertNull(WalletParser.parse("Google Wallet", "Card added to Wallet"))
        assertNull(WalletParser.parse("Ticket", "Your boarding pass for gate 12 is ready"))
        assertNull(WalletParser.parse(null, null))
    }

    @Test
    fun minorUnits() {
        assertEquals(5, WalletParser.toMinor("0,05"))
        assertEquals(1200, WalletParser.toMinor("12"))
        assertEquals(123400, WalletParser.toMinor("1.234"))
        assertEquals(123400, WalletParser.toMinor("1,234"))
    }
}
