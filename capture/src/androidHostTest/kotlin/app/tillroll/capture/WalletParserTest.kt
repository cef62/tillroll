package app.tillroll.capture

import app.tillroll.shared.domain.Currency.EUR
import app.tillroll.shared.domain.Currency.USD
import app.tillroll.shared.domain.Money
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** The bundled rules file, as the app ships it. */
val bundledRules: WalletRules by lazy { WalletRules.parse(File("../rules/rules.json").readText()) }

// Every fixture of spike 1A (ADR 0030), run against the bundled rules file. `real` are the shapes of real Wallet
// notifications from the 7-day log, anonymised: merchant names and card nicknames replaced, amounts and spacing kept.
// `synthetic` are 1A's edge cases and its review regressions.
class WalletParserTest {
    private val parser = WalletParser(bundledRules)

    private fun pay(
        minor: Long,
        currency: app.tillroll.shared.domain.Currency,
        merchant: String,
        card: String? = null,
    ) = WalletPayment(Money(minor, currency), merchant, card)

    private val real =
        listOf(
            Triple("PIZZERIA CORSO", "€33.50 with credito blu", pay(3350, EUR, "PIZZERIA CORSO", "credito blu")),
            Triple("Supermercato", "€35.07 with Anna & Bo", pay(3507, EUR, "Supermercato", "Anna & Bo")),
            Triple("MARKETMARKET", "€16.32 with my debit", pay(1632, EUR, "MARKETMARKET", "my debit")),
            Triple("RAIL - TICKETS", "€134.80 with credito blu", pay(13480, EUR, "RAIL - TICKETS", "credito blu")),
            Triple("SumUp  *corner kiosk", "€7.40 with my debit", pay(740, EUR, "SumUp  *corner kiosk", "my debit")),
            // Second log pull: a card with no nickname shows its default name with the last digits.
            Triple("PIZZA ROMA", "€51.30 with Bank MC ••1234", pay(5130, EUR, "PIZZA ROMA", "Bank MC ••1234")),
            Triple("AIRLINE-EUR", "€330.00 with Bank MC ••1234", pay(33000, EUR, "AIRLINE-EUR", "Bank MC ••1234")),
            Triple("THE PUB", "€12.00 with my debit", pay(1200, EUR, "THE PUB", "my debit")),
            // USD as Wallet's activity list shows it with an English UI; not yet seen in a notification (ADR 0031).
            Triple("Burger Place", "US$18.30 with my debit", pay(1830, USD, "Burger Place", "my debit")),
        )

    @Test
    fun parsesEveryRealPayment() {
        real.forEach { (title, text, want) -> assertEquals(want, parser.parse(title, text), "$title | $text") }
    }

    private val synthetic =
        listOf<Triple<String, String?, WalletPayment>>(
            Triple("Bar Centrale", "4,50 € con Visa •••• 1234", pay(450, EUR, "Bar Centrale", "Visa •••• 1234")),
            Triple("Coop", "1.234,56 € con Mastercard •••• 9876", pay(123456, EUR, "Coop", "Mastercard •••• 9876")),
            Triple("Farmacia", "€ 12,00", pay(1200, EUR, "Farmacia")),
            Triple("Corner Deli", "$12.34 with Visa •••• 1234", pay(1234, USD, "Corner Deli", "Visa •••• 1234")),
            Triple("Gas Station 42", "US$1,234.56 with Amex", pay(123456, USD, "Gas Station 42", "Amex")),
            Triple("Taxi", "Paid 30 USD", pay(3000, USD, "Taxi")),
            Triple("€7.20", "at Museum Shop", pay(720, EUR, "Museum Shop")),
            Triple("Caffè", "1\u00A0234,00 €", pay(123400, EUR, "Caffè")),
            // 1A review round 1: CLDR Italian format has U+00A0 before the symbol, U+202F groups.
            Triple("Bar", "4,50\u00A0€", pay(450, EUR, "Bar")),
            Triple("Bar", "€\u00A04,50", pay(450, EUR, "Bar")),
            Triple("Bar", "1.234,50\u00A0USD", pay(123450, USD, "Bar")),
            Triple("Bar", "1\u202F234,56 €", pay(123456, EUR, "Bar")),
            // First amount wins, sign kept, one decimal digit.
            Triple("Bar", "4,50 € 3 articoli", pay(450, EUR, "Bar")),
            Triple("Bar", "-€4,50", pay(-450, EUR, "Bar")),
            Triple("Bar", "−4,50 €", pay(-450, EUR, "Bar")),
            Triple("Bar", "$12.5", pay(1250, USD, "Bar")),
            Triple("Bar", "$1,234", pay(123400, USD, "Bar")),
            Triple("Bar", "1.234 €", pay(123400, EUR, "Bar")),
            // 1A review round 2: card or route digits before a symbol-first amount.
            Triple("Bar", "Visa •••• 1234 €4,50", pay(450, EUR, "Bar")),
            Triple("Bus", "Linea 90 €1,50", pay(150, EUR, "Bus")),
            Triple("Gas", "Visa 1234 USD 5.00", pay(500, USD, "Gas")),
            // 1A review round 3: a decimal amount keeps its currency when a number follows.
            Triple("Bar", "4,50 € 12.12.2026", pay(450, EUR, "Bar")),
            Triple("Bar", "4,50 € 12,00 € risparmiati", pay(450, EUR, "Bar")),
            // Amount only in the title.
            Triple("€12.34 at Shop", "Visa •••• 1234", pay(1234, EUR, "Shop")),
            Triple("€12.34 at Shop", null, pay(1234, EUR, "Shop")),
            // 2A review round 1 (R1-m1): an amount after the merchant in the title; the text is the card, not the shop.
            Triple("Shop €12.34", "Visa •••• 1234", pay(1234, EUR, "Shop")),
            Triple("Shop €12.34", null, pay(1234, EUR, "Shop")),
            Triple("Parking 2€/h", "Visa •••• 1234", pay(200, EUR, "Parking")),
            // 2A review round 2 (R2-m2): space-grouped thousands stay whole; a title with no letters before the amount
            // is all amount; a flight number stays in the merchant.
            Triple("1 234,56€", "Shop", pay(123456, EUR, "Shop")),
            Triple("Shop 1 234,56€", null, pay(123456, EUR, "Shop")),
            Triple("Volo AZ 123 €45,00", "Visa •••• 1234", pay(4500, EUR, "Volo AZ 123")),
            // PR 23 Copilot review: an integer card number before an attached symbol; spaces around the symbol in a title.
            Triple("Bar", "Visa 1234 €5", pay(500, EUR, "Bar")),
            Triple("Bar", "12 € 3 articoli", pay(1200, EUR, "Bar")),
            Triple("Shop 12,34 €", "Visa •••• 1234", pay(1234, EUR, "Shop")),
            Triple("Shop € 12.34", null, pay(1234, EUR, "Shop")),
            // 2A: a text wrapped over two lines still reads.
            Triple("PIZZERIA CORSO", "€33.50 with\ncredito blu", pay(3350, EUR, "PIZZERIA CORSO", "credito blu")),
        )

    @Test
    fun parsesEverySyntheticPayment() {
        synthetic.forEach { (title, text, want) -> assertEquals(want, parser.parse(title, text), "$title | $text") }
    }

    @Test
    fun ignoresNonPayments() {
        assertNull(parser.parse("Google Wallet", "Card added to Wallet"))
        assertNull(parser.parse("Ticket", "Your boarding pass for gate 12 is ready"))
        assertNull(parser.parse(null, null))
        assertNull(parser.parse("", "€4.50 with my debit"))
        // Real Wallet notifications that are not payments (channel wallet.silent_notifications).
        assertNull(parser.parse("Preparing your receipt", "We're adding the location to your receipt"))
        // An amount past Money's ±2^53 bound is not a payment, not a crash.
        assertNull(parser.parse("Bar", "€99999999999999.00"))
        assertNull(parser.parse("Bar", "€999999999999999999999999.00"))
    }

    @Test
    fun rejectsBrokenRulesFiles() {
        val ok = File("../rules/rules.json").readText()
        assertFailsWith<IllegalArgumentException> { WalletRules.parse(ok.replace("\"format\": 1", "\"format\": 2")) }
        // A template without an amount group.
        assertFailsWith<IllegalArgumentException> { WalletRules.parse(ok.replace("(?<amount>.+)\"}", "(.+)\"}")) }
        // A regular expression that does not compile.
        assertFailsWith<IllegalArgumentException> { WalletRules.parse(ok.replace("(?<card>.+)", "(?<card>.+")) }
        // An unknown currency.
        assertFailsWith<IllegalArgumentException> { WalletRules.parse(ok.replace("\"USD\"}", "\"GBP\"}")) }
        assertFailsWith<IllegalArgumentException> { WalletRules.parse("""{"format":1,"version":1,"wallet":{}}""") }
        // Review R2-m1: a text pattern that does not compile, in a template whose groups are all in the title.
        assertFailsWith<IllegalArgumentException> {
            WalletRules.parse(
                ok.replace("\"text\": \".*\"}", "\"text\": \"(\"}"),
            )
        }
        // Review R1-m2: text that looks like a group but compiles to none (escaped paren, character class).
        assertFailsWith<IllegalArgumentException> { WalletRules.parse(ok.replace(AMOUNT_TEXT, ESCAPED)) }
        assertFailsWith<IllegalArgumentException> { WalletRules.parse(ok.replace(AMOUNT_TEXT, IN_CLASS)) }
    }
}

// The amount-in-text template's text in rules.json, and two look-alikes that define no group (JSON-escaped).
private const val AMOUNT_TEXT = "\"text\": \"(?<amount>.+)\"}"
private const val ESCAPED = "\"text\": \"\\\\(?<amount>.+\"}"
private const val IN_CLASS = "\"text\": \"[(?<amount>)]*.+\"}"
