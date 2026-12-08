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
}
