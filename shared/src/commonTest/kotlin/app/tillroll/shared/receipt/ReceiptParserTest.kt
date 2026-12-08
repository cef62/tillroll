package app.tillroll.shared.receipt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReceiptParserTest {
    private fun ocr(vararg lines: String) = OcrReceipt(lines = lines.map { OcrLine(it) })

    @Test
    fun amountsReadBothDecimalStylesAndSkipDates() {
        assertEquals(listOf(123456L, 2345L), ReceiptParser.amounts("1.234,56 EUR 23,45"))
        assertEquals(listOf(123456L, 2345L), ReceiptParser.amounts("$1,234.56 23.45"))
        assertEquals(listOf(2345L), ReceiptParser.amounts("23 ,45"))
        assertEquals(emptyList(), ReceiptParser.amounts("08.12.2026 15:32"))
        assertEquals(listOf(1250L), ReceiptParser.amounts("2 12,50"))
    }

    @Test
    fun italianTotalSkipsSubtotalVatAndCash() {
        val p =
            ReceiptParser.parse(
                ocr(
                    "SUBTOTALE 30,00",
                    "SCONTO -6,55",
                    "TOTALE COMPLESSIVO 23,45",
                    "di cui IVA 4,23",
                    "CONTANTI 50,00",
                    "RESTO 26,55",
                ),
            )
        assertEquals(Country.IT, p.country.value)
        assertEquals(2345L, p.total.value)
        assertEquals("EUR", p.currency)
    }

    @Test
    fun usTotalSkipsTaxAndTipSuggestionsAndTakesPostTipTotal() {
        val p =
            ReceiptParser.parse(
                ocr("SUBTOTAL 41.50", "TAX 3.50", "TOTAL 45.00", "18% TIP 8.10 TOTAL 53.10", "TIP 9.00", "TOTAL 54.00"),
            )
        assertEquals(Country.US, p.country.value)
        assertEquals(5400L, p.total.value)
    }

    @Test
    fun totalOnSameRowInSeparateBlock() {
        val lines =
            listOf(
                OcrLine("TOTALE EURO", left = 10, top = 500, right = 200, bottom = 530, block = 3),
                OcrLine("IVA 22% 1,00", left = 10, top = 540, right = 200, bottom = 570, block = 3),
                OcrLine("23,45", left = 400, top = 502, right = 480, bottom = 528, block = 4),
            )
        assertEquals(2345L, ReceiptParser.parse(OcrReceipt(lines = lines), Country.IT).total.value)
    }

    @Test
    fun ambiguousDateFollowsCountry() {
        assertEquals(
            "2026-04-03",
            ReceiptParser
                .parse(ocr("03/04/2026 10:15"), Country.IT)
                .date.value
                .toString(),
        )
        assertEquals(
            "2026-03-04",
            ReceiptParser
                .parse(ocr("03/04/26 10:15"), Country.US)
                .date.value
                .toString(),
        )
        // Day 13 cannot be a month: swap even when the country says otherwise.
        assertEquals(
            "2026-12-13",
            ReceiptParser
                .parse(ocr("12/13/2026"), Country.IT)
                .date.value
                .toString(),
        )
    }

    @Test
    fun dateNextToTimeBeatsOtherDates() {
        val p = ReceiptParser.parse(ocr("Scadenza punti 31/12/2027", "08-12-2026 15:32 DOC.N. 0042-0017"), Country.IT)
        assertEquals("2026-12-08", p.date.value.toString())
        assertEquals(
            "2026-12-08",
            ReceiptParser
                .parse(ocr("Dec 8, 2026"), Country.US)
                .date.value
                .toString(),
        )
        assertEquals(
            "2026-12-08",
            ReceiptParser
                .parse(ocr("8 DIC 2026"), Country.IT)
                .date.value
                .toString(),
        )
        assertNull(ReceiptParser.parse(ocr("31/02/2026"), Country.IT).date.value)
    }

    @Test
    fun shopIsFirstCleanTopLine() {
        val p =
            ReceiptParser.parse(
                ocr("DOCUMENTO COMMERCIALE", "Bottega Rossi S.r.l.", "Via Roma 1", "P.IVA 01234567890"),
            )
        assertEquals("Bottega Rossi S.r.l.", p.shop.value)
        assertNull(ReceiptParser.parse(ocr("123 Main St", "TEL 555-0100")).shop.value)
    }

    // Regressions from adversarial review round 1 (PR #10).

    private fun total(vararg lines: String) = ReceiptParser.parse(ocr(*lines)).total.value

    @Test
    fun spacedSubTotaleIsNotTheTotal() {
        assertEquals(
            2500L,
            total("BOTTEGA", "SUB TOTALE 30,00", "SCONTO FEDELTA -5,00", "TOTALE 25,00", "08-12-2026 15:32"),
        )
    }

    @Test
    fun couponsAndRoundingDoNotBeatTheAmountPaid() {
        assertEquals(500L, total("MARKET", "SUBTOTAL 80.00", "TOTAL COUPONS 75.00", "TOTAL 5.00", "12/08/2026 10:00"))
        assertEquals(
            2345L,
            total("BAR", "TOTALE COMPLESSIVO 23,47", "DI CUI IVA 4,23", "ARROTONDAMENTO -0,02", "IMPORTO PAGATO 23,45"),
        )
    }

    @Test
    fun dottedTimeIsNotAnAmountAndCountsAsTime() {
        assertEquals(120L, total("BAR", "CAFFE 1,20", "08-12-2026 15.32"))
        val p = ReceiptParser.parse(ocr("Reso entro 30/12/2026", "Punti 01/01/2026", "08-12-2026 15.32"), Country.IT)
        assertEquals("2026-12-08", p.date.value.toString())
    }

    @Test
    fun expiryDateNeverWins() {
        val p =
            ReceiptParser.parse(
                ocr("BAR", "TOTALE 5,00", "08/12/2026", "BUONO VALIDO FINO AL 31/01/2027 23:59"),
                Country.IT,
            )
        assertEquals("2026-12-08", p.date.value.toString())
    }

    // Regressions from adversarial review round 2 (PR #10).

    @Test
    fun dottedTimesAnywhereInItalyButNotInTheUs() {
        assertEquals(120L, total("CAFFE 1,20", "08-12-2026 ORE 15.32"))
        assertEquals(120L, total("CAFFE 1,20", "15.32 08-12-2026"))
        val us =
            ReceiptParser.parse(
                ocr("TOTAL 45.00", "12/08/2026", "REWARDS BALANCE AS OF 12/01/2026 5.00"),
                Country.US,
            )
        assertEquals("2026-12-08", us.date.value.toString())
    }

    @Test
    fun expressIsNotAnExpiryWord() {
        val amex =
            ReceiptParser.parse(
                ocr("AMERICAN EXPRESS 12/08/2026 19:42", "RETURNS ACCEPTED 12/15/2026"),
                Country.US,
            )
        assertEquals("2026-12-08", amex.date.value.toString())
        assertEquals(
            "2026-12-08",
            ReceiptParser
                .parse(ocr("CARREFOUR EXPRESS 08/12/2026 15:32"), Country.IT)
                .date.value
                .toString(),
        )
    }

    // OCR-robustness rules from the first run on real receipts (invented text, same kinds of misreads).

    @Test
    fun misreadLabelWordsStillCount() {
        assertEquals("TOTAL 51.80", ReceiptParser.canon("Iotal 51.80"))
        assertEquals("IMPORTO PAGATO", ReceiptParser.canon("TAPORTO PAGATO"))
        assertEquals("ACCOUNT", ReceiptParser.canon("ACCOUNT"))
        assertEquals(5180L, total("Subtotel $41.00", "Tax $3.42", "Iip $7.38", "Iotal $51.80"))
        assertEquals(1067L, total("Subtotal $9.85", "Tax $0.82", "Payment $10.67", "Change Due $0.00"))
    }

    @Test
    fun damagedDatesAreRead() {
        fun date(vararg l: String) =
            ReceiptParser
                .parse(ocr(*l), Country.IT)
                .date.value
                .toString()
        assertEquals("2026-11-26", date("26.11--2026 18:03 DOC N. 1"))
        assertEquals("2026-12-02", date("0212.2026 20:11 DOC.N.1"))
        assertEquals("2026-10-19", date("19-10-2826 17:25"))
        assertEquals("2026-11-23", date("23/11/26 17: 46"))
        assertEquals("null", date("Gazzetta del 1/7/93"))
    }

    @Test
    fun shopFromSplitLogoAndMisreadLetters() {
        fun shop(vararg l: Pair<String, Int>) =
            ReceiptParser
                .parse(OcrReceipt(lines = l.map { (t, top) -> OcrLine(t, 100, top, 400, top + 60) }))
                .shop.value
        assertEquals("THE LINQ", shop("THE" to 100, "LINQ" to 150, "3535 S Las Vegas Blvd" to 300))
        assertEquals("Starbucks @ Mall", shop("Starbucks @" to 100, "Mall" to 170, "Store # 1" to 250))
        assertEquals("FARMACIA S.ZENO SNC", shop("FARMACIA S.ZEN0 SNC" to 100, "DI ROSSI MARIO & C." to 160))
        assertNull(shop("info@shop.example" to 100))
    }
}
