package app.tillroll.spending

import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

class FormatTest {
    @Test
    fun amounts() {
        assertEquals("€0.00", eur("0").display())
        assertEquals("€4.80", eur("4.8").display())
        assertEquals("€999.99", eur("999.99").display())
        assertEquals("€1,000.00", eur("1000").display())
        assertEquals("$1,741.47", usd("1741.47").display())
        assertEquals("-€1,234,567.05", eur("-1234567.05").display())
        assertEquals("-€0.05", eur("-0.05").display())
    }

    @Test
    fun months() {
        assertEquals("December 2026", YearMonth(2026, 12).display())
        assertEquals("February 2028", YearMonth(2028, 2).display())
    }

    @Test
    fun dates() {
        assertEquals("Dec 10", LocalDate(2026, 12, 10).displayShort())
        assertEquals("May 1", LocalDate(2027, 5, 1).displayShort())
        assertEquals("January 5, 2027", LocalDate(2027, 1, 5).display())
    }
}

class ParseLimitTest {
    @Test
    fun acceptsPositiveAmountsWithPointOrComma() {
        assertEquals(eur("250"), parseLimit("250", eur("0").currency))
        assertEquals(eur("99.5"), parseLimit(" 99,50 ", eur("0").currency))
        assertEquals(usd("0.01"), parseLimit("0.01", usd("0").currency))
    }

    @Test
    fun rejectsEverythingElse() {
        listOf("", "0", "0.00", "-5", "1.234", "1,000.00", "€5", "abc", "99999999999999999").forEach {
            assertEquals(null, parseLimit(it, eur("0").currency), it)
        }
    }
}
