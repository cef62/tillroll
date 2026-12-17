package app.tillroll.scan.receipt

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

    // OCR-robustness rules from the first run on real receipts. Invented text with the same kinds of misreads:
    // never copy real receipt text here (public repo).

    @Test
    fun misreadLabelWordsStillCount() {
        assertEquals("TOTAL 31.40", ReceiptParser.canon("Iotal 31.40"))
        assertEquals("IMPORTO PAGATO", ReceiptParser.canon("TAPORTO PAGATO"))
        assertEquals("ACCOUNT", ReceiptParser.canon("ACCOUNT"))
        assertEquals(3140L, total("Subtotel $25.00", "Tax $2.10", "Iip $4.30", "Iotal $31.40"))
        assertEquals(1418L, total("Subtotal $13.10", "Tax $1.08", "Payment $14.18", "Change Due $0.00"))
    }

    @Test
    fun damagedDatesAreRead() {
        fun date(vararg l: String) =
            ReceiptParser
                .parse(ocr(*l), Country.IT)
                .date.value
                .toString()
        assertEquals("2026-03-14", date("14.03--2026 09:41 DOC N. 1"))
        assertEquals("2026-05-09", date("0905.2026 12:07 DOC.N.1"))
        assertEquals("2026-02-21", date("21-02-2826 08:55"))
        assertEquals("2026-06-17", date("17/06/26 11: 32"))
        assertEquals("null", date("Gazzetta del 1/7/93"))
    }

    @Test
    fun shopFromSplitLogoAndMisreadLetters() {
        fun shop(vararg l: Pair<String, Int>) =
            ReceiptParser
                .parse(OcrReceipt(lines = l.map { (t, top) -> OcrLine(t, 100, top, 400, top + 60) }))
                .shop.value
        assertEquals("THE OWL", shop("THE" to 100, "OWL" to 150, "12 Harbor Rd" to 300))
        assertEquals("Starbucks @ Mall", shop("Starbucks @" to 100, "Mall" to 170, "Store # 1" to 250))
        assertEquals("FARMACIA S.MARCO SNC", shop("FARMACIA S.MARC0 SNC" to 100, "DI ROSSI MARIO & C." to 160))
        assertNull(shop("info@shop.example" to 100))
    }

    // Regressions from adversarial review round 3 (PR #10).

    @Test
    fun round3RulesStayNarrow() {
        assertEquals("TOTALE 3,50", ReceiptParser.canon("TOTALF 3,50"))
        assertEquals(1200L, ReceiptParser.parse(ocr("Previous payment 150.00", "Amount 12.00"), Country.US).total.value)

        fun date(vararg l: String) =
            ReceiptParser
                .parse(ocr(*l), Country.IT)
                .date.value
                .toString()
        assertEquals("2026-03-12", date("LOTTO 05-11-2345", "12/03/2026"))
        assertEquals("2026-03-12", date("COD 0510-2027", "12/03/2026"))

        fun shop(vararg l: Pair<String, Int>) =
            ReceiptParser
                .parse(OcrReceipt(lines = l.map { (t, top) -> OcrLine(t, 100, top, 400, top + 60) }))
                .shop.value
        assertEquals("MEGAMART", shop("MEGAMART" to 100, "Save more every day" to 160))
        assertEquals("20TH CENTURY CAFE", shop("20TH CENTURY CAFE" to 100))
        assertEquals("COOP CENTRO", shop("C00P CENTRO" to 100, "Via Roma 1" to 300))
        assertNull(shop("info @ shop.example" to 100))
    }

    // Regressions from Copilot review (PR #10).

    @Test
    fun copilotReviewCases() {
        assertEquals(
            5400L,
            ReceiptParser.parse(ocr("AMOUNT DUE 45.00", "TIP 9.00", "TOTAL 54.00"), Country.US).total.value,
        )
        assertEquals(500L, ReceiptParser.parse(ocr("TOTALE 5,00 08-12-2026 15.32"), Country.IT).total.value)
        assertEquals(
            2345L,
            ReceiptParser
                .parse(
                    ocr("TOTALE COMPLESSIVO", "CONTANTI 50,00", "RESTO 26,55", "TOTALE EURO 23,45"),
                    Country.IT,
                ).total.value,
        )
    }

    // ---- time (step 2B): links a scan to a Google Pay payment ----

    private fun time(
        country: Country,
        vararg lines: String,
    ) = ReceiptParser
        .parse(ocr(*lines), country)
        .time.value
        ?.toString()

    @Test
    fun timeIsReadNextToTheDateInBothCountries() {
        assertEquals("15:32", time(Country.IT, "BOTTEGA VERDI", "TOTALE 12,00", "08-12-2026 15:32"))
        assertEquals("15:32", time(Country.IT, "08/12/2026 15.32"))
        assertEquals("15:32", time(Country.IT, "15.32 08/12/2026"))
        assertEquals("09:05", time(Country.IT, "DATA 08/12/2026", "ORE 9.05"))
        assertEquals("17:46", time(Country.IT, "08.12.2026 17: 46"))
        assertEquals("17:32", time(Country.US, "12/01/2026 5:32 PM"))
        assertEquals("00:05", time(Country.US, "12/01/2026 12:05 AM"))
        assertEquals("12:05", time(Country.US, "12/01/2026 12:05 P.M."))
        assertEquals("09:41", time(Country.US, "12/01/2026 09:41:17"))
    }

    @Test
    fun timeOnTheDateLineBeatsOneElsewhere() {
        // An opening-hours line above, the transaction's date and time below.
        assertEquals(
            "18:20",
            time(Country.IT, "APERTO 08:00 20:00", "TOTALE 12,00", "08/12/2026 18:20"),
        )
        // The date alone on its line: the time comes from its own line.
        assertEquals("18:20", time(Country.US, "12/08/2026", "TIME 18:20"))
    }

    @Test
    fun timeIsNotInventedFromAmountsCodesOrExpiryLines() {
        // In the US 5.00 next to a date is a balance, never a time.
        assertNull(time(Country.US, "12/01/2026 5.00", "TOTAL 5.00"))
        assertNull(time(Country.IT, "SCADENZA 31/12/2026 23:59", "TOTALE 3,00"))
        assertNull(time(Country.IT, "TOTALE 12,00", "08/12/2026"))
        assertNull(time(Country.US, "12/01/2026 25:61"))
        assertNull(time(Country.US, "12/01/2026 13:05 PM"))
        assertNull(time(Country.IT, "1:23:45:67"))
    }

    // Review round 1 (PR 26): opening hours beat a labelled time; "AM" inside "AMEX" made a 24-hour time unreadable.
    @Test
    fun labelledTimeBeatsOpeningHoursAndCardNamesAreNotAmPm() {
        assertEquals("18:20", time(Country.IT, "ORARIO 7:30-20:00", "TOTALE 12,00", "08/12/2026", "ORE 18.20"))
        assertEquals("15:45", time(Country.US, "12/01/2026 15:45 AMEX"))
        assertEquals("15:45", time(Country.US, "12/01/2026 3:45 PM AMEX"))
        // Opening hours alone are never the purchase time.
        assertNull(time(Country.US, "HOURS MON-FRI 9:00 - 21:00", "TOTAL 3.00", "12/01/2026"))
        // A labelled time still loses to the time on the date's line.
        assertEquals("18:25", time(Country.IT, "ORE 18.20", "08/12/2026 18:25"))
    }

    // Review round 2 (PR 26): the opening-hours skip must not drop a time line that only names the weekday.
    @Test
    fun weekdayTimeLinesAreStillRead() {
        assertEquals("15:32", time(Country.US, "SHOP", "12/01/2026", "MON 3:32 PM", "TOTAL 5.00"))
        assertEquals("15:32", time(Country.IT, "NEGOZIO", "01/12/2026", "LUN 15:32", "TOTALE 5,00"))
        assertEquals("20:15", time(Country.US, "SHOP", "12/01/2026", "CLOSED 8:15 PM"))
        assertNull(time(Country.IT, "LUN-SAB 8:30 - 19:30", "TOTALE 5,00", "01/12/2026"))
        assertNull(time(Country.US, "SHOP", "OPEN 7:00AM-11:00PM", "TOTAL 5.00"))
        assertNull(time(Country.US, "MON-FRI 7:00 AM - 11:00 PM", "TOTAL 5.00"))
    }
}
