package app.tillroll.tripexport

import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Rebuilds the owner's real claim sheet (CSV export of it) row for row. The sheet is personal data and never in the
 * repository: the test runs only with `TRIP_SAMPLE_CSV=<path>` and prints counts only (ADR 0091's rule).
 *
 * Each sheet row holds one charged amount and its conversion; the charged currency is the one whose conversion
 * gives the other cell. Each rebuilt row, from the shipped template, must match all five cells (amounts compared
 * without the sheet's € formatting); a row whose date does not read counts as a mismatch. The sheet's EUR total is not compared, because the
 * sheet converts the USD total instead of adding its EUR column (ADR 0170).
 */
class OwnerSampleTest {
    @Test
    fun ownerSheetRebuildsRowForRow() {
        val path = System.getenv("TRIP_SAMPLE_CSV") ?: return
        val lines = File(path).readLines().drop(1).dropLast(1)
        // An empty or truncated sample would pass as "0 of 0".
        assertTrue(lines.isNotEmpty(), "the sample has no expense rows")
        val usdToEur = Fixtures.rates.rates.getValue(Currency.USD to Currency.EUR)
        var matched = 0
        lines.forEachIndexed { i, line ->
            // Any failure counts as a mismatch and is never rethrown: its message would quote a private cell.
            if (runCatching { rowMatches(i, line, usdToEur) }.getOrDefault(false)) matched++
        }
        println("OwnerSample: $matched of ${lines.size} rows match")
        assertEquals(lines.size, matched)
    }

    private fun rowMatches(
        i: Int,
        line: String,
        usdToEur: Rate,
    ): Boolean {
        val sheet = split(line)

        fun n(s: String) = s.replace("€", "").replace(",", "").trim()
        val (usd, eur) = n(sheet[2]) to n(sheet[3])
        val date = parseLongEn(sheet[0]) ?: return false
        val charged =
            if (convert(Money.parse(usd, Currency.USD), Currency.EUR, usdToEur).toDecimal() == eur) {
                Fixtures.expense("s$i", date.toString(), usd, Currency.USD)
            } else {
                Fixtures.expense("s$i", date.toString(), eur, Currency.EUR)
            }
        // The shipped template, every cell: date as the sheet prints it, reason, both amounts, payment form.
        val out =
            csv(Templates.EXPENSE_CLAIM.copy(totals = false), listOf(Fixtures.row(charged, sheet[1])), Fixtures.rates)
        val row = split(out.removePrefix("\uFEFF").split("\r\n")[1])
        return row == listOf(sheet[0], sheet[1], usd, eur, sheet[4])
    }

    private fun parseLongEn(text: String): LocalDate? {
        val m = Regex("""([A-Z][a-z]+) (\d{1,2}), (\d{4})""").matchEntire(text) ?: return null
        val month = Month.entries.firstOrNull { it.name.equals(m.groupValues[1], ignoreCase = true) } ?: return null
        return LocalDate(m.groupValues[3].toInt(), month, m.groupValues[2].toInt())
    }

    // RFC 4180 fields: quoted fields may hold commas (a sheet's "1,234.56 €").
    private fun split(line: String): List<String> {
        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        // A doubled quote inside a quoted field is one literal quote.
        while (i < line.length) {
            val c = line[i++]
            when {
                c == '"' && quoted && line.getOrNull(i) == '"' -> cell.append(c).also { i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> cells += cell.toString().also { cell.clear() }
                else -> cell.append(c)
            }
        }
        return cells + cell.toString()
    }
}
