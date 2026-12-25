package app.tillroll.tripexport

import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.tripexport.Fixtures.attachment
import app.tillroll.tripexport.Fixtures.expense
import app.tillroll.tripexport.Fixtures.rates
import app.tillroll.tripexport.Fixtures.row
import app.tillroll.tripexport.Fixtures.trip
import kotlinx.datetime.LocalDate
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.time.measureTime

class TripExportTest {
    // Tests run in the module folder. Set UPDATE_GOLDEN=1 to rewrite the files after a deliberate change, then
    // review the diff: a golden file is the spec, byte for byte.
    private fun assertGolden(
        name: String,
        actual: String,
    ) {
        val file = File("src/androidHostTest/golden", name)
        if (System.getenv("UPDATE_GOLDEN") == "1") file.writeText(actual)
        assertEquals(file.readText(), actual)
    }

    @Test
    fun templateOneIsByteExact() = assertGolden("expense-claim.csv", csv(Templates.EXPENSE_CLAIM, trip, rates))

    @Test
    fun allFieldsTemplateIsByteExact() = assertGolden("all-fields.csv", csv(Fixtures.allFields, trip, rates))

    @Test
    fun shippedTemplateFileIsTemplateOne() {
        assertEquals(Templates.EXPENSE_CLAIM, Templates.parse(File("templates/expense-claim.json").readText()))
    }

    @Test
    fun foreignChargeShowsBothAmounts() {
        val hotel = csv(Templates.EXPENSE_CLAIM, listOf(trip[5]), rates).split("\r\n")[1]
        // USD as charged, EUR at the export rate: 1385.29 * 0.92 = 1274.4668. The card's own EUR is not used.
        assertEquals("\"March 5, 2026\",hotel,1385.29,1274.47,card", hotel)
        val parking = csv(Templates.EXPENSE_CLAIM, listOf(trip[0]), rates).split("\r\n")[1]
        assertEquals("\"March 2, 2026\",airport parking,196.20,180.00,card", parking)
    }

    @Test
    fun totalsEqualTheSumOfRoundedRows() {
        val lines = csv(Templates.EXPENSE_CLAIM, trip, rates).removePrefix("\uFEFF").trimEnd().split("\r\n")
        val body = lines.drop(1).dropLast(1).map { it.split(",").let { c -> c[c.size - 3] to c[c.size - 2] } }
        val totals = lines.last().split(",")
        assertEquals(body.sumOf { it.first.toBigDecimal() }.toPlainString(), totals[2])
        assertEquals(body.sumOf { it.second.toBigDecimal() }.toPlainString(), totals[3])
    }

    @Test
    fun conversionRoundsHalfAwayFromZeroAndHandlesTheLimits() {
        val r = Rate.parse("0.5")!!
        assertEquals(Money(1, Currency.EUR), convert(Money(1, Currency.USD), Currency.EUR, r))
        assertEquals(Money(-1, Currency.EUR), convert(Money(-1, Currency.USD), Currency.EUR, r))
        assertEquals(Money(948, Currency.EUR), convert(Money(1030, Currency.USD), Currency.EUR, Rate.parse("0.92")!!))
        // The largest amount at a rate of 1 is exact; at 1000 it is out of Money's range and refused, not wrapped.
        val max = Money(Money.MAX_MINOR, Currency.USD)
        assertEquals(Money(Money.MAX_MINOR, Currency.EUR), convert(max, Currency.EUR, Rate.parse("1")!!))
        assertFailsWith<IllegalArgumentException> { convert(max, Currency.EUR, Rate.parse("1000")!!) }
        assertEquals(
            Money(Money.MAX_MINOR / 1000 * 1000, Currency.EUR),
            convert(Money(Money.MAX_MINOR / 1000, Currency.USD), Currency.EUR, Rate.parse("1000")!!),
        )
    }

    @Test
    fun rateParsing() {
        assertEquals(1_090_000, Rate.parse("1.09")!!.micros)
        assertEquals(1_090_000, Rate.parse(" 1,09 ")!!.micros)
        assertEquals(1_042_312, Rate.parse("1.042312")!!.micros)
        assertEquals("1.0423", Rate.parse("1.042300").toString())
        assertEquals("0.92", Rate.parse("0.92").toString())
        assertEquals("2.00", Rate.parse("2").toString())
        listOf("", "0", "0.0", "-1", "1.0000001", "1e3", "1000.01", "abc", "1.", ".5").forEach {
            assertNull(Rate.parse(it), it)
        }
    }

    @Test
    fun formulaHeadersAreGuardedLikeCells() {
        // Review round 1 (m2): headers come from a picked file too.
        val t = Fixtures.allFields.copy(columns = listOf(Column("=HYPERLINK(\"x\")", Field.AMOUNT, Currency.EUR)))
        assertEquals("\uFEFF\"'=HYPERLINK(\"\"x\"\")\"\r\n", csv(t, emptyList(), Rates(emptyMap())))
    }

    @Test
    fun templateNamesCompareTrimmedAndIgnoringCase() {
        assertTrue(Templates.sameName("Expense claim (USD and EUR) ", Templates.EXPENSE_CLAIM.name))
        assertTrue(Templates.sameName(" acme", "ACME"))
        assertTrue(!Templates.sameName("Acme 2", "Acme"))
        // Review round 2 (N3): the comparison and the stored file name use one normalisation.
        listOf("ΤΑΣ claim" to "τασ claim", "İstanbul" to "istanbul", "Acme " to "acme").forEach { (a, b) ->
            assertEquals(Templates.sameName(a, b), Templates.nameKey(a) == Templates.nameKey(b))
        }
    }

    @Test
    fun receiptNamesFitInAFileName() {
        // Review round 2 (N2): 100 literal characters plus a long CJK category stay under 255 UTF-8 bytes with ".jpg".
        val t = Templates.EXPENSE_CLAIM.copy(receipts = "{date}_${"a".repeat(100)}_{category}")
        val name =
            receiptNames(
                t,
                listOf(row(trip[0].expense, "収".repeat(80)) to listOf(attachment("a", "e01"))),
            ).single().name
        assertTrue((name + "_99.jpg").encodeToByteArray().size <= 255, "${name.encodeToByteArray().size} bytes")
        assertTrue(name.startsWith("2026-03-02_aaa") && name.endsWith("収"))
    }

    @Test
    fun typedDates() {
        val jan2 = LocalDate(2026, 3, 2)
        listOf("2026-03-02", " 2026/03/02 ", "20260302", "2026.03.02").forEach { assertEquals(jan2, parseDate(it), it) }
        listOf("", "2026-3-2", "2027-02-30", "02/01/2027", "0999-01-01", "2026-03-02x").forEach {
            assertNull(parseDate(it), it)
        }
    }

    @Test
    fun missingRateIsRefused() {
        val onlyOne = Rates(mapOf((Currency.EUR to Currency.USD) to Rate.parse("1.09")!!))
        assertFailsWith<IllegalArgumentException> { csv(Templates.EXPENSE_CLAIM, trip, onlyOne) }
        assertEquals(
            setOf(Currency.EUR to Currency.USD, Currency.USD to Currency.EUR),
            neededRates(Templates.EXPENSE_CLAIM, trip),
        )
        assertEquals(setOf(Currency.USD to Currency.EUR), neededRates(Fixtures.allFields, trip))
        assertEquals(emptySet(), neededRates(Fixtures.allFields, trip.take(2)))
    }

    @Test
    fun emptyTripWritesHeaderAndZeroTotals() {
        assertEquals(
            "\uFEFFexpense date,expense reason,amount $,amount €,\"payment form (cash, cc, …)\"\r\n,,0.00,0.00,\r\n",
            csv(Templates.EXPENSE_CLAIM, emptyList(), Rates(emptyMap())),
        )
    }

    @Test
    fun selectionKeepsConfirmedWorkExpensesInRangeOldestFirst() {
        val late = Instant.parse("2026-12-20T10:00:00Z")
        val all =
            listOf(
                expense("b", "2026-03-05", "2.00", Currency.USD, createdAt = late),
                expense("a", "2026-03-05", "1.00", Currency.USD),
                expense("first", "2026-03-02", "1.00", Currency.EUR),
                expense("last", "2026-03-09", "1.00", Currency.USD),
                expense("before", "2026-03-01", "1.00", Currency.EUR),
                expense("after", "2026-03-10", "1.00", Currency.USD),
                expense("private", "2026-03-05", "1.00", Currency.USD, work = false),
                expense("draft", "2026-03-05", "1.00", Currency.USD, status = ExpenseStatus.DRAFT),
                expense("privateDraft", "2026-03-05", "1.00", Currency.USD, work = false, status = ExpenseStatus.DRAFT),
            )
        val s = select(all, LocalDate(2026, 3, 2), LocalDate(2026, 3, 9))
        assertEquals(listOf("first", "a", "b", "last"), s.expenses.map { it.id.value })
        assertEquals(1, s.draftsLeftOut)
    }

    @Test
    fun receiptNamesFollowTheTemplateWithSuffixesOnClashes() {
        val r1 = row(expense("x1", "2026-03-05", "1.00", Currency.USD), "Food")
        val r2 = row(expense("x2", "2026-03-05", "2.00", Currency.USD), "food")
        val r3 = row(expense("x3", "2026-03-06", "2.00", Currency.USD), "US sim / data", AccountKind.CASH)
        val r4 = row(expense("x4", "2026-03-06", "2.00", Currency.USD), null)
        val names =
            receiptNames(
                Templates.EXPENSE_CLAIM,
                listOf(
                    r1 to listOf(attachment("p2", "x1", at = 2), attachment("p1", "x1", at = 1)),
                    r2 to listOf(attachment("p3", "x2"), attachment("pdf", "x2", "application/pdf")),
                    r3 to listOf(attachment("p4", "x3", "image/png")),
                    r4 to listOf(attachment("p5", "x4")),
                ),
            )
        assertEquals(
            listOf(
                "p1" to "2026-03-05_food",
                "p2" to "2026-03-05_food_2",
                "p3" to "2026-03-05_food_3",
                "pdf" to "2026-03-05_food",
                "p4" to "2026-03-06_us-sim-data",
                "p5" to "2026-03-06_uncategorised",
            ),
            names.map { it.attachment.id.value to it.name },
        )
        assertTrue(names.first { it.attachment.id.value == "p4" }.isImage)
        assertEquals(
            "receipt 2026-03-06 caffè",
            receiptNames(
                Fixtures.allFields,
                listOf(row(r3.expense, "Caffè!") to listOf(attachment("q", "x3"))),
            ).single().name,
        )
    }

    @Test
    fun templatesParseAndBadOnesAreRefusedWithoutQuotingTheFile() {
        assertEquals(Fixtures.allFields, Templates.parse(Templates.encode(Fixtures.allFields)))
        // A valid amount column, and a template around any columns and extra fields.
        val eur = """{"header":"a","value":"amount","currency":"EUR"}"""

        fun t(
            columns: String = eur,
            extra: String = "",
            format: Int = 1,
            name: String = "x",
        ) = """{"format":$format,"name":"$name",$extra"columns":[$columns]}"""
        val bad =
            mapOf(
                "secret receipt text" to "not valid",
                t(format = 2) to "format 2",
                t(name = " ") to "no name",
                t(columns = "") to "no columns",
                t(columns = """{"header":"a","value":"date"}""") to "no amount column",
                t(columns = """{"header":"a","value":"amount"}""") to "no currency",
                t(columns = """{"header":"a","value":"date","currency":"EUR"}""") to "but no amount",
                t(columns = """{"header":"a","value":"amount","currency":"GBP"}""") to "not valid",
                t(columns = """{"header":"a","value":"vendor"}""") to "not valid",
                t(extra = """"extra":1,""") to "not valid",
                t(extra = """"receipts":"{category}",""") to "need {date}",
                t(extra = """"receipts":"../{date}",""") to "need {date}",
                t(extra = """"receipts":".{date}",""") to "need {date}",
                t(extra = """"receipts":"{date}:{shop}",""") to "only {date}",
                t(extra = """"receipts":"{date}${"a".repeat(101)}",""") to "up to 100",
                // Review round 2 (N2): a placeholder repeated would get around the cap.
                t(extra = """"receipts":"{date}{category}{category}",""") to "once each",
                // Review round 1 (m3): a column is named by number, never by its header text.
                t(columns = """{"header":"secret-header-text","value":"amount"}""") to "column 1 has no currency",
            )
        // A dot between placeholders is fine; only a leading one (a hidden file) is refused.
        Templates.parse(t(extra = """"receipts":"{date}.{category}","""))
        bad.forEach { (text, reason) ->
            val e = assertFailsWith<TemplateException>(text) { Templates.parse(text) }
            assertTrue(reason.lowercase() in e.message!!.lowercase(), "${e.message} should say '$reason'")
            assertTrue("secret" !in e.message!!)
        }
    }

    @Test
    fun twoHundredExpensesExportInUnderTwoSeconds() {
        val rows = (0 until 200).map { i -> trip[i % trip.size] }
        val names = rows.mapIndexed { i, r -> r to listOf(attachment("a$i", r.expense.id.value)) }
        val time =
            measureTime {
                csv(Templates.EXPENSE_CLAIM, rows, rates)
                receiptNames(Templates.EXPENSE_CLAIM, names)
            }
        println("TripExportPerf: 200 expenses CSV and receipt names in $time")
        assertTrue(time.inWholeMilliseconds < 2000, "took $time")
    }
}

class EcbTest {
    @Test
    fun readsTheUsdRateAndDate() {
        val xml =
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <gesmes:Envelope xmlns:gesmes="http://www.gesmes.org/xml/2002-08-01" xmlns="http://www.ecb.int/vocabulary/2002-08-01/eurofxref">
            <Cube><Cube time='2026-12-18'>
            <Cube currency='JPY' rate='161.92'/><Cube currency='USD' rate='1.0423'/><Cube currency='GBP' rate='0.8301'/>
            </Cube></Cube></gesmes:Envelope>
            """.trimIndent()
        val rate = parseEcbDaily(xml)!!
        assertEquals(LocalDate(2026, 12, 18), rate.date)
        assertEquals("1.0423", rate.usdPerEur.toString())
        assertEquals("0.959417", rate.usdPerEur.inverse().toString())
        assertNull(parseEcbDaily(xml.replace("USD", "XXX")))
        assertNull(parseEcbDaily(xml.replace("2026-12-18", "2026-13-45")))
        assertNull(parseEcbDaily("<html>captive portal</html>"))
    }
}
