package app.tillroll.scan.receipt

enum class Country { IT, US }

data class ReceiptDate(
    val year: Int,
    val month: Int,
    val day: Int,
) {
    override fun toString() = "$year-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
}

data class ReceiptTime(
    val hour: Int,
    val minute: Int,
) {
    override fun toString() = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}

/** A parsed field plus why the parser chose it, so failures can be grouped by cause. */
data class Found<T>(
    val value: T?,
    val reason: String,
)

data class ParsedReceipt(
    val country: Found<Country>,
    /** Amount paid in minor units (cents) of the country's currency. */
    val total: Found<Long>,
    val date: Found<ReceiptDate>,
    /** Time printed on the receipt, local to the shop: matches the scan to a Google Pay payment (step 2B). */
    val time: Found<ReceiptTime> = Found(null, "not read"),
    val shop: Found<String>,
) {
    val currency: String? get() = country.value?.let { if (it == Country.IT) "EUR" else "USD" }
}

/**
 * Parser v0 for Italian and US receipts (spike 1B). Keyword and layout heuristics only; step 2B replaces it with
 * whatever the spike's failure analysis asks for.
 */
object ReceiptParser {
    fun parse(
        ocr: OcrReceipt,
        countryHint: Country? = null,
    ): ParsedReceipt {
        // Reading order: top to bottom by box centre. Lines without boxes keep their order (stable sort).
        val lines = ocr.lines.filter { it.text.isNotBlank() }.sortedBy { it.top + it.bottom }
        val country = countryHint?.let { Found(it, "hint") } ?: detectCountry(lines)
        val (date, dateLine) = findDateLine(lines, country.value ?: Country.IT)
        return ParsedReceipt(
            country = country,
            total = findTotal(lines, country.value ?: Country.IT),
            date = date,
            time = findTime(lines, dateLine, country.value ?: Country.IT),
            shop = findShop(lines),
        )
    }

    // ---- country ----

    private val itWords =
        Regex("""\b(TOTALE|IVA|EURO?|SCONTRINO|DOCUMENTO COMMERCIALE|CONTANTI?|RESTO|PAGAMENTO)\b|€""")
    private val usWords = Regex("""\b(TOTAL|TAX|SUBTOTAL|USD|CHANGE|BALANCE|THANK YOU)\b|\$""")

    internal fun detectCountry(lines: List<OcrLine>): Found<Country> {
        val text = lines.joinToString("\n") { it.text.uppercase() }
        val it = itWords.findAll(text).count()
        val us = usWords.findAll(text).count()
        return when {
            it > us -> Found(Country.IT, "keywords $it:$us")
            us > it -> Found(Country.US, "keywords $it:$us")
            else -> Found(null, "keywords tie $it:$us")
        }
    }

    // ---- amounts ----

    // 1.234,56 · 1,234.56 · 23,45 · 23.45 · "23 ,45" (OCR spaces). Not followed by more digits, so dates
    // like 08.12.2026 do not match. No space as a thousands separator: "2 12,50" is quantity 2 at 12,50.
    private val amount = Regex("""(?<![\d.,])(\d{1,3}(?:[.,]\d{3})+|\d+)\s?[.,]\s?(\d{2})(?![.,]?\d)""")

    internal fun amounts(text: String): List<Long> =
        amount
            .findAll(text)
            .map { m ->
                m.groupValues[1].filter(Char::isDigit).toLong() * 100 +
                    m.groupValues[2].toLong()
            }.toList()

    // ---- total ----

    private class Label(
        val regex: Regex,
        val priority: Int,
    )

    private val itLabels =
        listOf(
            Label(Regex("""\bTOTALE\s+(COMPLESSIVO|EURO?|DOCUMENTO)\b"""), 3),
            // Cash rounding: the amount paid can differ from TOTALE COMPLESSIVO by a few cents.
            Label(Regex("""\bIMPORTO\s+PAGATO\b"""), 4),
            Label(Regex("""(?<!SUB[\s-]?)\bTOTALE\b"""), 2),
            Label(Regex("""\bPAGAMENTO\s+(ELETTRONICO|CARTA|BANCOMAT)\b"""), 1),
        )
    private val usLabels =
        listOf(
            Label(Regex("""\b(GRAND\s+TOTAL|TOTAL\s+DUE)\b"""), 3),
            // Same rank as TOTAL: "AMOUNT DUE 45.00", "TIP 9.00", "TOTAL 54.00" must give the post-tip 54.00.
            Label(Regex("""\b(AMOUNT\s+DUE|BALANCE\s+DUE)\b"""), 2),
            Label(Regex("""(?<!SUB[\s-]?)\bTOTAL\b"""), 2),
            Label(Regex("""\b(AMOUNT|PURCHASE|PAYMENT)\b"""), 1),
        )

    // Lines that carry a total-like word but not the amount paid.
    private val notTotal =
        Regex(
            """\b(SUB\s?-?TOTALE?|IVA|TAX|SCONT[OI]|SAVINGS?|SAVED|DISCOUNTS?|ARTICOLI|PEZZI|ITEMS?|QTY|COUPONS?|""" +
                """TIP|GRATUITY|RESTO|CHANGE|CONTANTI?|CASH|TENDER(ED)?|NON RISCOSSO|POINTS?|PUNTI|REWARDS?|RISPARMIO|REGULAR|ARROTONDAMENTO|TYPE|METHOD|PREVIOUS)\b|%""",
        )
    private val cashLine = Regex("""\b(CONTANTI?|RESTO|CASH|CHANGE|TENDER(ED)?)\b""")

    internal fun findTotal(
        lines: List<OcrLine>,
        country: Country,
    ): Found<Long> {
        val labels = if (country == Country.IT) itLabels else usLabels
        var best: Pair<Int, Long>? = null
        var bestReason = ""
        lines.forEachIndexed { i, line ->
            val text = canon(line.text)
            val label = labels.firstOrNull { it.regex.containsMatchIn(text) } ?: return@forEachIndexed
            // "TOTAL TAX", "TOTALE IVA": the label word with a qualifier that makes it not the total.
            if (notTotal.containsMatchIn(text.replace(label.regex, " "))) return@forEachIndexed
            val (value, where) = amountFor(lines, i, country) ?: return@forEachIndexed
            val current = best
            // Same priority: keep the larger (a slip's "TOTAL" after a tip beats the pre-tip one).
            if (current == null ||
                label.priority > current.first ||
                (label.priority == current.first && value > current.second)
            ) {
                best = label.priority to value
                bestReason = "label p${label.priority} $where"
            }
        }
        best?.let { return Found(it.second, bestReason) }
        val fallback =
            lines
                .filterNot {
                    cashLine.containsMatchIn(it.text.uppercase())
                }.flatMap { amounts(if (country == Country.IT) dottedTime.replace(it.text, " ") else it.text) }
                .maxOrNull()
        return if (fallback != null) Found(fallback, "no label, largest amount") else Found(null, "no amount")
    }

    // OCR misreads label letters ("Iotal", "TAPORTO PAGATO"). A word this close to a label word counts as it:
    // one wrong letter for words up to 6 letters, two for longer ones ("ACCOUNT" stays, "AMOUNT" is too short).
    private val labelWords =
        listOf(
            "TOTAL",
            "TOTALE",
            "SUBTOTAL",
            "SUBTOTALE",
            "IMPORTO",
            "PAGATO",
            "COMPLESSIVO",
            "PAGAMENTO",
            "ELETTRONICO",
            "AMOUNT",
            "BALANCE",
            "PAYMENT",
        )
    private val word = Regex("""[A-Z0-9]{4,}""")

    internal fun canon(text: String): String =
        word.replace(text.uppercase()) { m ->
            val w = m.value
            if (w in labelWords || w.count(Char::isLetter) < 3) return@replace w
            labelWords
                .map { it to distance(w, it) }
                .filter { (k, d) -> d <= if (k.length <= 6) 1 else 2 }
                // Ties go to the word of the same length: "TOTALF" is TOTALE, not TOTAL.
                .minWithOrNull(compareBy({ it.second }, { kotlin.math.abs(it.first.length - w.length) }))
                ?.first ?: w
        }

    private fun distance(
        a: String,
        b: String,
    ): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val cur = IntArray(b.length + 1)
            cur[0] = i + 1
            for (j in b.indices) {
                cur[j + 1] = minOf(prev[j + 1] + 1, cur[j] + 1, prev[j] + if (a[i] == b[j]) 0 else 1)
            }
            prev = cur
        }
        return prev[b.length]
    }

    /** Amount on the label's own line, else on the nearest row to its right, else on the next line. */
    private fun amountFor(
        lines: List<OcrLine>,
        i: Int,
        country: Country,
    ): Pair<Long, String>? {
        // In Italy "15.32" next to a date is a time, never an amount.
        fun cleanAmounts(text: String) = amounts(if (country == Country.IT) dottedTime.replace(text, " ") else text)
        val line = lines[i]
        cleanAmounts(line.text).lastOrNull()?.let { return it to "same line" }
        if (line.bottom > line.top) {
            val mid = line.top + line.bottom
            // ponytail: nearest box centre only; a photo skewed by most of a row height still picks the wrong row.
            // Upgrade: store ML Kit's line angle and project along it (ADR 0020).
            lines
                .filter { it !== line && it.left >= line.left && it.top < line.bottom && it.bottom > line.top }
                .filter { cleanAmounts(it.text).isNotEmpty() }
                .minByOrNull { kotlin.math.abs(it.top + it.bottom - mid) }
                ?.let { cleanAmounts(it.text).last() }
                ?.let { return it to "same row" }
        }
        // The next line is its own row when it has a label of its own: "CONTANTI 50,00" is cash, not the total.
        val next = lines.getOrNull(i + 1)?.takeIf { !notTotal.containsMatchIn(canon(it.text)) } ?: return null
        return cleanAmounts(next.text).lastOrNull()?.let { it to "next line" }
    }

    // ---- date ----

    // OCR doubles or drops a separator: "14.03--2026", "0905.2026".
    private val numericDate =
        Regex("""(?<![\d/.-])(\d{1,2})\s?[./-]{1,2}\s?(\d{1,2})\s?[./-]{1,2}\s?(\d{4}|\d{2})(?![\d/.-])""")

    // A glued date counts only with a time after it: "0510-2027" alone is more likely a code.
    private val gluedDate = Regex("""(?<![\d/.-])(\d{2})(\d{2})[./-](20\d{2})(?=\s+\d{1,2}[:.]\s?\d{2}(?!\d))""")
    private val isoDate = Regex("""(?<!\d)(20\d{2})-(\d{2})-(\d{2})(?!\d)""")
    private val itMonths = listOf("GEN", "FEB", "MAR", "APR", "MAG", "GIU", "LUG", "AGO", "SET", "OTT", "NOV", "DIC")
    private val usMonths = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
    private val itNamed = Regex("""(?<!\d)(\d{1,2})\s*(${itMonths.joinToString("|")})[A-Z]*\.?\s*(\d{4})(?!\d)""")
    private val usNamed = Regex("""\b(${usMonths.joinToString("|")})[A-Z]*\.?\s*(\d{1,2}),?\s*(\d{4})(?!\d)""")

    private val time = Regex("""(?<!\d)\d{1,2}:\s?\d{2}(?!\d)""")

    // Italian receipts also print the time as 15.32, next to the date or after "ORE". Only in Italy: there amounts
    // use a comma, while on a US receipt "12/01/2026 5.00" is a balance.
    private val dottedTime =
        Regex(
            numericDate.pattern + """\s+\d{1,2}\.\d{2}(?!\d)|\bORE\s+\d{1,2}[.:]\d{2}(?!\d)|""" +
                """(?<![\d.,])\d{1,2}\.\d{2}\s+""" + numericDate.pattern,
        )
    private val expiry = Regex("""\b(SCAD\w*|VALID[OA]?|FINO AL|ENTRO|EXP|EXPIRES?|EXPIRY|UNTIL|THROUGH)\b""")

    internal fun findDate(
        lines: List<OcrLine>,
        country: Country,
    ): Found<ReceiptDate> = findDateLine(lines, country).first

    /** The date and the line it was read from (where its time usually is). */
    private fun findDateLine(
        lines: List<OcrLine>,
        country: Country,
    ): Pair<Found<ReceiptDate>, OcrLine?> {
        val found = mutableListOf<Triple<ReceiptDate, String, OcrLine>>()
        for (line in lines) {
            val text = line.text.uppercase()
            if (expiry.containsMatchIn(text)) continue
            val withTime = time.containsMatchIn(text) || (country == Country.IT && dottedTime.containsMatchIn(text))
            val tag = if (withTime) "with time" else "alone"
            isoDate.findAll(text).forEach { m ->
                valid(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())?.let {
                    found += Triple(it, "iso $tag", line)
                }
            }
            (numericDate.findAll(text) + gluedDate.findAll(text)).forEach { m ->
                val (a, b, y) = m.destructured
                val year =
                    when {
                        // Receipts are recent: "93" is not 2093.
                        y.length == 2 -> if (y.toInt() < 50) 2000 + y.toInt() else return@forEach
                        // OCR reads 0 as 8, 6 or 9 in "202x" ("2826"); other years like 2345 are codes, not dates.
                        y[0] == '2' && y[1] in "869" && y[2] == '2' -> 2000 + y.takeLast(2).toInt()
                        else -> y.toInt()
                    }
                val (day, month) = if (country == Country.IT) a.toInt() to b.toInt() else b.toInt() to a.toInt()
                val date = valid(year, month, day)
                when {
                    date != null -> found += Triple(date, "numeric $tag", line)
                    // The other order is valid: e.g. a US-format date on a receipt detected as Italian.
                    else -> valid(year, day, month)?.let { found += Triple(it, "numeric swapped $tag", line) }
                }
            }
            val named = if (country == Country.IT) itNamed else usNamed
            named.findAll(text).forEach { m ->
                val g = m.groupValues
                val date =
                    if (country == Country.IT) {
                        valid(g[3].toInt(), itMonths.indexOf(g[2]) + 1, g[1].toInt())
                    } else {
                        valid(g[3].toInt(), usMonths.indexOf(g[1]) + 1, g[2].toInt())
                    }
                date?.let { found += Triple(it, "named $tag", line) }
            }
        }
        // A date printed next to a time is the transaction date; others may be expiry or loyalty dates.
        val pick = found.firstOrNull { it.second.endsWith("with time") } ?: found.firstOrNull()
        val date: Found<ReceiptDate> = pick?.let { Found(it.first, it.second) } ?: Found(null, "no date")
        return date to pick?.third
    }

    // ---- time ----

    // 15:32, 15:32:07, "17: 46" (OCR space), 5:32 PM. Seconds are dropped.
    private val clock = Regex("""(?<![\d:])(\d{1,2}):\s?(\d{2})(?::\d{2})?(?![\d:])\s*([AP]\.?M\b\.?)?""")

    // A time line of its own ("ORE 18.20", "TIME 18:20") beats any other; opening hours are never the purchase time.
    private val timeLabel = Regex("""\b(ORE|ORA|TIME)\b""")

    // A time range ("9:00 - 21:00") or an opening-hours word; a weekday alone ("MON 3:32 PM") is a purchase time.
    private val openingHours =
        Regex(
            """\b(ORARIO|ORARI|APERTO|APERTI|HOURS)\b""" +
                """|\d{1,2}[:.]\d{2}\s*(?:[AP]\.?M\.?)?\s*[-–]\s*\d{1,2}[:.]\d{2}""",
        )

    // Italy also prints 15.32: right after the date, before it, or after ORE (the shapes dottedTime skips).
    private val dottedAfterDate = Regex(numericDate.pattern + """\s+(\d{1,2})\.(\d{2})(?!\d)""")
    private val dottedBeforeDate = Regex("""(?<![\d.,])(\d{1,2})\.(\d{2})\s+""" + numericDate.pattern)
    private val oreClock = Regex("""\bORE\s+(\d{1,2})[.:](\d{2})(?!\d)""")

    /**
     * The time on the date's line, else the first time anywhere (some receipts print it on its own line). Lines
     * with an expiry word are skipped, as for dates. 12 AM is 00, 12 PM is 12.
     */
    internal fun findTime(
        lines: List<OcrLine>,
        dateLine: OcrLine?,
        country: Country,
    ): Found<ReceiptTime> {
        fun read(line: OcrLine): ReceiptTime? {
            val text = line.text.uppercase()
            if (expiry.containsMatchIn(text)) return null
            clock.findAll(text).forEach { m ->
                var h = m.groupValues[1].toInt()
                val min = m.groupValues[2].toInt()
                val half = m.groupValues[3].firstOrNull()
                if (half != null) {
                    if (h !in 1..12) return@forEach
                    h = h % 12 + if (half == 'P') 12 else 0
                }
                if (h in 0..23 && min in 0..59) return ReceiptTime(h, min)
            }
            if (country == Country.IT) {
                val dotted =
                    dottedAfterDate.find(text)?.groupValues?.takeLast(2)
                        ?: dottedBeforeDate.find(text)?.groupValues?.slice(1..2)
                        ?: oreClock.find(text)?.groupValues?.slice(1..2)
                dotted?.let { (h, min) ->
                    if (h.toInt() in 0..23 && min.toInt() in 0..59) return ReceiptTime(h.toInt(), min.toInt())
                }
            }
            return null
        }
        dateLine?.let(::read)?.let { return Found(it, "date line") }
        val candidates = lines.filterNot { openingHours.containsMatchIn(it.text.uppercase()) }
        for (line in candidates.filter { timeLabel.containsMatchIn(it.text.uppercase()) }) {
            read(line)?.let { return Found(it, "time line") }
        }
        for (line in candidates) read(line)?.let { return Found(it, "own line") }
        return Found(null, "no time")
    }

    private fun valid(
        year: Int,
        month: Int,
        day: Int,
    ): ReceiptDate? {
        val days = intArrayOf(31, if (year % 4 == 0) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        return if (year in 2000..2099 &&
            month in 1..12 &&
            day in 1..days[month - 1]
        ) {
            ReceiptDate(year, month, day)
        } else {
            null
        }
    }

    // ---- shop ----

    private val notShop =
        Regex(
            """\b(TEL|PHONE|FAX|P\.?\s?IVA|PARTITA|C\.?F|CODICE|DOCUMENTO|COMMERCIALE|SCONTRINO|FISCALE|RICEVUTA|""" +
                """RECEIPT|WELCOME|BENVENUT[IO]|GRAZIE|THANK|STORE|CASSA|CASSIERE|OPERATORE|CASHIER|WWW|HTTPS?)\b|@(?!\s*$)|#\s*\d""",
        )

    // Address words reject a line only next to a number: "MAIN STREET PHARMACY" is a shop, "88 Elm St" is not.
    private val address =
        Regex(
            """\b(VIA|V\.LE|VIALE|PIAZZA|P\.ZZA|CORSO|C\.SO|LARGO|STREET|ST|AVE|AVENUE|RD|ROAD|BLVD|DR|SUITE|STE)\b""",
        )

    internal fun findShop(lines: List<OcrLine>): Found<String> {
        // The shop name is printed first; look only at the top lines so a footer never wins.
        val top = lines.take(6)
        val i = top.indexOfFirst(::cleanShopLine)
        if (i < 0) return Found(null, "no clean top line")
        val line = top[i]
        val next = top.getOrNull(i + 1)
        // A logo split over two lines ("THE" / "OWL"): join a short name with the clean line
        // right under it.
        val joined =
            next != null &&
                line.text.count(Char::isLetter) <= 12 &&
                // Slogans, branches and owners' names are longer than a logo's second word.
                next.text.count(Char::isLetter) <= 8 &&
                cleanShopLine(next) &&
                next.text.none(Char::isDigit) &&
                next.top < line.bottom + (line.bottom - line.top)
        val text = if (joined) "${line.text.trim()} ${next.text.trim()}" else line.text.trim()
        // OCR reads O as 0 inside words ("S.MARC0").
        // Only zeros not touching other digits: "20TH" and "100MONTADITOS" stay as they are.
        val fixed =
            Regex(
                """(?<=[A-Za-z])0+(?![1-9])|(?<![0-9])0+(?=[A-Za-z])""",
            ).replace(text) { "O".repeat(it.value.length) }
        return Found(fixed, if (joined) "top lines ${i + 1}-${i + 2}" else "top line ${i + 1}")
    }

    private fun cleanShopLine(line: OcrLine): Boolean {
        val text = line.text.trim()
        val upper = text.uppercase()
        val letters = text.count(Char::isLetter)
        val digits = text.count(Char::isDigit)
        return letters >= 3 &&
            digits * 2 < letters &&
            !notShop.containsMatchIn(upper) &&
            !(digits > 0 && address.containsMatchIn(upper))
    }
}
