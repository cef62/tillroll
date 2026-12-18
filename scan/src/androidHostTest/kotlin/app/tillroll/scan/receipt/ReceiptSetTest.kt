package app.tillroll.scan.receipt

import kotlinx.serialization.json.Json
import java.io.File
import java.math.BigDecimal
import java.text.Normalizer
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Receipt set harness: the parser over a folder of `<image>.ocr.json` files plus the 0C `receipts.csv` ground truth
 * (format in test-fixtures/README.md). The synthetic set is committed; the real set stays outside git. CI reads it
 * from the RECEIPT_SET_0C secret (ADR 0090); locally it runs with `scripts/receipt-report.sh <folder>`.
 */
class ReceiptSetTest {
    @Test
    fun syntheticSetParsesCorrectly() {
        val report = Report.of(File("../test-fixtures/ocr-synthetic"))
        assertEquals(emptyList(), report.failures.map { it.toString() })
    }

    // Regressions from adversarial review round 1 (PR #10): the harness must read every CSV the 0C checker accepts.
    private val head = "file,total,currency,date,shop,payment,kind"
    private val ocr =
        """{"lines":[{"text":"BOTTEGA ROSSI"},{"text":"TOTALE COMPLESSIVO 83,50"},{"text":"08-12-2026 15:32"}]}"""

    private fun failures(
        csv: String,
        json: String = ocr,
    ): List<String> {
        val dir = createTempDirectory("receipts").toFile()
        File(dir, "receipts.csv").writeText(csv)
        File(dir, "a.jpg.ocr.json").writeText(json)
        return Report.of(dir).failures.map { it.toString() }
    }

    @Test
    fun totalsWithFewerDecimalsBomAndEmptyDateAreRead() {
        assertEquals(emptyList(), failures("$head\na.jpg,83.5,EUR,2026-12-08,Bottega Rossi,card,other\n"))
        assertEquals(
            emptyList(),
            failures("$head\na.jpg,1656,EUR,2026-12-08,Bottega Rossi,card,other\n", ocr.replace("83,50", "1656,00")),
        )
        assertEquals(
            emptyList(),
            failures("\uFEFF$head\r\na.jpg,83.50,EUR,2026-12-08,\"Bottega Rossi\",card,other\r\n"),
        )
        val noDate = """{"lines":[{"text":"BOTTEGA ROSSI"},{"text":"TOTALE COMPLESSIVO 83,50"}]}"""
        assertEquals(emptyList(), failures("$head\na.jpg,83.50,EUR,,Bottega Rossi,card,other\n", noDate))
    }

    @Test
    fun shopMatchIgnoresAccentsButNotGenericWords() {
        assertTrue(Report.sameShop("Caffè Nero", "CAFFE' NERO"))
        assertTrue(Report.sameShop("Esselunga", "ESSELUNGA S.P.A."))
        assertFalse(Report.sameShop("Ristorante Da Mario", "RISTORANTE"))
        assertFalse(Report.sameShop("Main Street Pharmacy", "PHARMACY"))
    }

    /**
     * Step 2B gate: on the real 0C set, each country's accuracy must not drop below the spike 1B result (ADR 0090).
     * In CI the set comes from a secret and the repository is public, so only counts are printed; the report with
     * receipt details is written only when TILLROLL_RECEIPTS_DETAILS=1 (`scripts/receipt-report.sh`).
     */
    @Test
    fun realSetDoesNotDropBelowSpike1B() {
        val dir = System.getenv("TILLROLL_RECEIPTS")?.takeIf { it.isNotBlank() } ?: return
        val details = System.getenv("TILLROLL_RECEIPTS_DETAILS") == "1"
        // Delete first, so a crash below never leaves an older run's report looking current.
        val out = File("build/reports/receipts/report.md").apply { delete() }
        val report =
            try {
                Report.of(File(dir))
            } catch (e: Exception) {
                // JSON and CSV errors quote their input, which is receipt text: in CI name the error only.
                if (details) throw e
                throw AssertionError("cannot read the receipt set: ${e::class.simpleName}")
            }
        println(report.counts())
        if (details) {
            out.parentFile.mkdirs()
            out.writeText(report.markdown())
            println("Report with failures written to ${out.absolutePath}")
        }
        for ((c, base) in SPIKE_1B) {
            val s = report.stats(c)
            // A smaller set could pass on easy receipts alone: it must hold at least the receipts 1B measured.
            assertTrue(s.n >= base.n, "$c: only ${s.n} receipts, spike 1B had ${base.n}")

            // k/n >= b/m, in integers.
            fun notBelow(
                k: Int,
                b: Int,
            ) = k.toLong() * base.n >= b.toLong() * s.n
            assertTrue(notBelow(s.total, base.total), "$c total ${s.total}/${s.n} below 1B ${base.total}/${base.n}")
            assertTrue(notBelow(s.date, base.date), "$c date ${s.date}/${s.n} below 1B ${base.date}/${base.n}")
            assertTrue(notBelow(s.shop, base.shop), "$c shop ${s.shop}/${s.n} below 1B ${base.shop}/${base.n}")
            assertTrue(s.maxMs < 3000, "$c slowest scan to result ${s.maxMs} ms")
        }
    }

    @Test
    fun countsHoldNoReceiptText() {
        val report = Report.of(File("../test-fixtures/ocr-synthetic"))
        val counts = report.counts()
        assertTrue("3/3" in counts, counts)
        for (word in listOf("Bottega", "BOTTEGA", "Diner", ".jpg", "expected")) assertFalse(word in counts, counts)
    }

    companion object {
        /** Spike 1B on the 0C set (ADR 0020, 0021): IT 11/10/10 of 12, US 13/12/11 of 14 (total, date, shop). */
        val SPIKE_1B =
            mapOf(
                Country.IT to Stats(n = 12, total = 11, date = 10, shop = 10, maxMs = 0),
                Country.US to Stats(n = 14, total = 13, date = 12, shop = 11, maxMs = 0),
            )
    }
}

private data class Truth(
    val file: String,
    val total: Long,
    val currency: String,
    /** Empty when the receipt prints no date. */
    val date: String,
    val shop: String,
)

data class Failure(
    val file: String,
    val country: Country,
    val field: String,
    val cause: String,
    val expected: String,
    val got: String,
) {
    override fun toString() = "$file $field: expected '$expected', got '$got' ($cause)"
}

class Stats(
    val n: Int,
    val total: Int,
    val date: Int,
    val shop: Int,
    val maxMs: Long,
) {
    fun pct(k: Int) = if (n == 0) 0.0 else 100.0 * k / n
}

private class Row(
    val truth: Truth,
    val country: Country,
    val parsed: ParsedReceipt?,
    val ms: Long,
)

class Report private constructor(
    private val rows: List<Row>,
) {
    val failures: List<Failure> =
        rows.flatMap { r ->
            val t = r.truth
            val p = r.parsed ?: return@flatMap listOf(fail(r, "ocr", "no .ocr.json", "file", "missing"))
            listOfNotNull(
                fail(r, "country", p.country.reason, t.currency, "${p.currency}").takeIf { p.currency != t.currency },
                fail(r, "total", p.total.reason, "${t.total}", "${p.total.value}").takeIf { p.total.value != t.total },
                // An empty truth date means the receipt prints none: the parser must find none too.
                fail(r, "date", p.date.reason, t.date, "${p.date.value}").takeIf {
                    (p.date.value?.toString() ?: "") !=
                        t.date
                },
                fail(r, "shop", p.shop.reason, t.shop, "${p.shop.value}").takeIf { !sameShop(t.shop, p.shop.value) },
            )
        }

    private fun fail(
        r: Row,
        field: String,
        cause: String,
        expected: String,
        got: String,
    ) = Failure(r.truth.file, r.country, field, cause, expected, got)

    fun stats(c: Country): Stats {
        val mine = rows.filter { it.country == c }

        fun ok(field: String) =
            mine.count { r ->
                failures.none {
                    it.file == r.truth.file &&
                        (it.field == field || it.field == "ocr")
                }
            }
        return Stats(mine.size, ok("total"), ok("date"), ok("shop"), mine.maxOfOrNull { it.ms } ?: 0)
    }

    /** Per-country counts only: safe for a public CI log. */
    fun counts(): String =
        buildString {
            appendLine("| Country | Receipts | Total | Date | Shop | Slowest scan to result |")
            appendLine("|---|---|---|---|---|---|")
            for (c in Country.entries) {
                val s = stats(c)
                appendLine("| $c | ${s.n} | ${s.total}/${s.n} | ${s.date}/${s.n} | ${s.shop}/${s.n} | ${s.maxMs} ms |")
            }
        }

    fun markdown(): String =
        buildString {
            appendLine("| Country | Receipts | Total | Date | Shop | Currency | Slowest scan to result |")
            appendLine("|---|---|---|---|---|---|---|")
            for (c in Country.entries) {
                val s = stats(c)
                // A missing OCR file is a currency miss too.
                val cur = s.n - failures.count { it.country == c && (it.field == "country" || it.field == "ocr") }

                fun cell(k: Int) = "$k/${s.n} (${"%.0f".format(s.pct(k))}%)"
                val cells = listOf(s.total, s.date, s.shop, cur).joinToString(" | ") { cell(it) }
                appendLine("| $c | ${s.n} | $cells | ${s.maxMs} ms |")
            }
            appendLine()
            appendLine("Failures by cause:")
            val byCause = failures.groupBy { "${it.country} ${it.field}: ${it.cause.substringBefore(' ')}" }
            for ((cause, list) in byCause.toSortedMap()) {
                appendLine("- $cause (${list.size})")
                list.forEach { appendLine("  - $it") }
            }
        }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun of(dir: File): Report {
            val rows =
                readCsv(File(dir, "receipts.csv")).map { t ->
                    val country = if (t.currency == "USD") Country.US else Country.IT
                    val f = File(dir, "${t.file}.ocr.json")
                    if (!f.exists()) {
                        Row(t, country, null, 0)
                    } else {
                        val ocr = json.decodeFromString<OcrReceipt>(f.readText())
                        Row(t, country, ReceiptParser.parse(ocr), ocr.ocrMs + ocr.parseMs)
                    }
                }
            return Report(rows)
        }

        private fun readCsv(f: File): List<Truth> {
            // Excel and Numbers write a byte order mark; check-receipts.py reads utf-8-sig for the same reason.
            val lines =
                f
                    .readText()
                    .removePrefix("\uFEFF")
                    .lines()
                    .filter { it.isNotBlank() }
            val head = splitCsv(lines.first())
            return lines.drop(1).map { line ->
                val v = head.zip(splitCsv(line)).toMap()
                // "23.45", "83.5" and "1656" are all valid totals in the 0C format.
                val total = BigDecimal(v.getValue("total")).movePointRight(2).longValueExact()
                Truth(v.getValue("file"), total, v.getValue("currency"), v.getValue("date"), v.getValue("shop"))
            }
        }

        /** RFC 4180 fields: quotes allow commas inside, "" is a literal quote. */
        private fun splitCsv(line: String): List<String> {
            val out = mutableListOf<String>()
            val cur = StringBuilder()
            var quoted = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                when {
                    quoted && ch == '"' && line.getOrNull(i + 1) == '"' -> cur.append('"').also { i++ }
                    ch == '"' -> quoted = !quoted
                    ch == ',' && !quoted -> out += cur.toString().trim().also { cur.clear() }
                    else -> cur.append(ch)
                }
                i++
            }
            return out + cur.toString().trim()
        }

        /**
         * The CSV holds the name as the owner wants it shown ("Esselunga"); the receipt prints "ESSELUNGA S.P.A.".
         * Match ignoring case, accents, spaces and punctuation when the parsed name contains the true one, or is
         * contained in it and covers at least 3/4 of it (so "RISTORANTE" alone does not match "Ristorante Da Mario").
         */
        fun sameShop(
            truth: String,
            parsed: String?,
        ): Boolean {
            fun norm(s: String) =
                Normalizer
                    .normalize(s, Normalizer.Form.NFD)
                    .uppercase()
                    .filter { it in 'A'..'Z' || it in '0'..'9' }
            val t = norm(truth)
            val p = norm(parsed ?: return false)
            return t.isNotEmpty() && (t in p || (p in t && p.length * 4 >= t.length * 3))
        }
    }
}
