package app.tillroll.shared.wallet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// `real` holds the shapes of real Wallet notifications from the 7-day log (ADR 0030), anonymised: merchant names and
// card nicknames are replaced, amounts and spacing kept. `payments` are synthetic edge cases.
class WalletParserTest {
    private val real =
        listOf(
            Triple("PIZZERIA CORSO", "€33.50 with credito blu", WalletPayment(3350, "EUR", "PIZZERIA CORSO")),
            Triple("Supermercato", "€35.07 with Anna & Bo", WalletPayment(3507, "EUR", "Supermercato")),
            Triple("MARKETMARKET", "€16.32 with my debit", WalletPayment(1632, "EUR", "MARKETMARKET")),
            Triple("RAIL - TICKETS", "€134.80 with credito blu", WalletPayment(13480, "EUR", "RAIL - TICKETS")),
            Triple("SumUp  *corner kiosk", "€7.40 with my debit", WalletPayment(740, "EUR", "SumUp  *corner kiosk")),
            // A card with no nickname shows its default name, including the last digits after the amount.
            Triple("PIZZERIA ROMA", "€51.30 with Bank Mastercard ••1234", WalletPayment(5130, "EUR", "PIZZERIA ROMA")),
            Triple("AIRLINE-EUR", "€330.00 with Bank Mastercard ••1234", WalletPayment(33000, "EUR", "AIRLINE-EUR")),
            Triple("THE PUB", "€12.00 with my debit", WalletPayment(1200, "EUR", "THE PUB")),
            // USD as Wallet's activity list shows it with an English UI; not yet seen in a notification.
            Triple("Burger Place", "US$18.30 with my debit", WalletPayment(1830, "USD", "Burger Place")),
        )

    @Test
    fun parsesEveryRealPayment() {
        real.forEach { (title, text, want) -> assertEquals(want, WalletParser.parse(title, text), "$title | $text") }
    }

    private val payments =
        listOf<Triple<String, String?, WalletPayment>>(
            Triple("Bar Centrale", "4,50 € con Visa •••• 1234", WalletPayment(450, "EUR", "Bar Centrale")),
            Triple("Coop", "1.234,56 € con Mastercard •••• 9876", WalletPayment(123456, "EUR", "Coop")),
            Triple("Farmacia", "€ 12,00", WalletPayment(1200, "EUR", "Farmacia")),
            Triple("Corner Deli", "$12.34 with Visa •••• 1234", WalletPayment(1234, "USD", "Corner Deli")),
            Triple("Gas Station 42", "US$1,234.56 with Amex", WalletPayment(123456, "USD", "Gas Station 42")),
            Triple("Taxi", "Paid 30 USD", WalletPayment(3000, "USD", "Taxi")),
            Triple("€7.20", "at Museum Shop", WalletPayment(720, "EUR", "Museum Shop")),
            Triple("Caffè", "1\u00A0234,00 €", WalletPayment(123400, "EUR", "Caffè")),
            // Review round 1: CLDR Italian format has U+00A0 before the symbol (M1), U+202F groups (m5).
            Triple("Bar", "4,50\u00A0€", WalletPayment(450, "EUR", "Bar")),
            Triple("Bar", "€\u00A04,50", WalletPayment(450, "EUR", "Bar")),
            Triple("Bar", "1.234,50\u00A0USD", WalletPayment(123450, "USD", "Bar")),
            Triple("Bar", "1\u202F234,56 €", WalletPayment(123456, "EUR", "Bar")),
            // First amount wins (m1), sign kept (m2), one decimal digit (m3).
            Triple("Bar", "4,50 € 3 articoli", WalletPayment(450, "EUR", "Bar")),
            Triple("Bar", "-€4,50", WalletPayment(-450, "EUR", "Bar")),
            Triple("Bar", "−4,50 €", WalletPayment(-450, "EUR", "Bar")),
            Triple("Bar", "$12.5", WalletPayment(1250, "USD", "Bar")),
            Triple("Bar", "$1,234", WalletPayment(123400, "USD", "Bar")),
            Triple("Bar", "1.234 €", WalletPayment(123400, "EUR", "Bar")),
            // Review round 2 (R2-m1): card or route digits before a symbol-first amount.
            Triple("Bar", "Visa •••• 1234 €4,50", WalletPayment(450, "EUR", "Bar")),
            Triple("Bus", "Linea 90 €1,50", WalletPayment(150, "EUR", "Bus")),
            Triple("Gas", "Visa 1234 USD 5.00", WalletPayment(500, "USD", "Gas")),
            // Review round 3 (R3-m1): a decimal amount keeps its currency when a number follows.
            Triple("Bar", "4,50 € 12.12.2026", WalletPayment(450, "EUR", "Bar")),
            Triple("Bar", "4,50 € 12,00 € risparmiati", WalletPayment(450, "EUR", "Bar")),
            // Amount only in the title (m4).
            Triple("€12.34 at Shop", "Visa •••• 1234", WalletPayment(1234, "EUR", "Shop")),
            Triple("€12.34 at Shop", null, WalletPayment(1234, "EUR", "Shop")),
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
        // Real Wallet notifications that are not payments (channel wallet.silent_notifications).
        assertNull(WalletParser.parse("Preparing your receipt", "We're adding the location to your receipt"))
    }

    @Test
    fun minorUnits() {
        assertEquals(5, WalletParser.toMinor("0,05"))
        assertEquals(1200, WalletParser.toMinor("12"))
        assertEquals(123400, WalletParser.toMinor("1.234"))
        assertEquals(123400, WalletParser.toMinor("1,234"))
        assertEquals(1250, WalletParser.toMinor("12,5"))
    }
}
