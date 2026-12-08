package app.tillroll.shared.receipt

import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Spike 1B harness: parser v0 over a folder of `<image>.ocr.json` files plus the 0C `receipts.csv` ground truth
 * (format in test-fixtures/README.md). The synthetic set runs in CI; the real set stays outside git and runs with
 * `scripts/receipt-report.sh <folder>` (sets TILLROLL_RECEIPTS).
 */
class ReceiptSetTest {
    @Test
    fun syntheticSetParsesCorrectly() {
        val report = Report.of(File("../test-fixtures/ocr-synthetic"))
        assertEquals(emptyList(), report.failures.map { it.toString() })
    }

    @Test
    fun realSetMeetsGate() {
        val dir = System.getenv("TILLROLL_RECEIPTS")?.takeIf { it.isNotBlank() } ?: return
        val report = Report.of(File(dir))
        val out = File("build/reports/receipts/report.md")
        out.parentFile.mkdirs()
        out.writeText(report.markdown())
        println(report.markdown())
        println("Report written to ${out.absolutePath}")
        // ADR 0013: each country on its own, at least 10 receipts each.
        for (c in Country.entries) {
            val s = report.stats(c)
            assertTrue(s.n >= 10, "$c: only ${s.n} receipts")
            assertTrue(s.pct(s.total) >= 85.0, "$c total ${s.total}/${s.n}")
            assertTrue(s.pct(s.date) >= 85.0, "$c date ${s.date}/${s.n}")
            assertTrue(s.pct(s.shop) >= 70.0, "$c shop ${s.shop}/${s.n}")
            assertTrue(s.maxMs < 3000, "$c slowest scan to result ${s.maxMs} ms")
        }
    }
}

private data class Truth(
    val file: String,
    val total: Long,
    val currency: String,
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
            val p =
                r.parsed ?: return@flatMap listOf(Failure(t.file, r.country, "ocr", "no .ocr.json", "file", "missing"))
            buildList {
                if (p.currency !=
                    t.currency
                ) {
                    add(Failure(t.file, r.country, "country", p.country.reason, t.currency, "${p.currency}"))
                }
                if (p.total.value !=
                    t.total
                ) {
                    add(Failure(t.file, r.country, "total", p.total.reason, "${t.total}", "${p.total.value}"))
                }
                if (p.date.value?.toString() !=
                    t.date
                ) {
                    add(Failure(t.file, r.country, "date", p.date.reason, t.date, "${p.date.value}"))
                }
                if (!sameShop(
                        t.shop,
                        p.shop.value,
                    )
                ) {
                    add(Failure(t.file, r.country, "shop", p.shop.reason, t.shop, "${p.shop.value}"))
                }
            }
        }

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

    fun markdown(): String =
        buildString {
            appendLine("| Country | Receipts | Total | Date | Shop | Currency | Slowest scan to result |")
            appendLine("|---|---|---|---|---|---|---|")
            for (c in Country.entries) {
                val s = stats(c)
                val cur = s.n - failures.count { it.country == c && it.field == "country" }

                fun cell(k: Int) = "$k/${s.n} (${"%.0f".format(s.pct(k))}%)"
                appendLine(
                    "| $c | ${s.n} | ${cell(
                        s.total,
                    )} | ${cell(s.date)} | ${cell(s.shop)} | ${cell(cur)} | ${s.maxMs} ms |",
                )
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
            val lines = f.readLines().filter { it.isNotBlank() }
            val head = splitCsv(lines.first())
            return lines.drop(1).map { line ->
                val v = head.zip(splitCsv(line)).toMap()
                val (whole, cents) = v.getValue("total").split('.')
                Truth(
                    v.getValue("file"),
                    whole.toLong() * 100 + cents.toLong(),
                    v.getValue("currency"),
                    v.getValue("date"),
                    v.getValue("shop"),
                )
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
         * Match when one contains the other, ignoring case, spaces and punctuation.
         */
        fun sameShop(
            truth: String,
            parsed: String?,
        ): Boolean {
            fun norm(s: String) = s.uppercase().filter(Char::isLetterOrDigit)
            val t = norm(truth)
            val p = norm(parsed ?: return false)
            return t.isNotEmpty() && (t in p || (p.length >= 4 && p in t))
        }
    }
}
