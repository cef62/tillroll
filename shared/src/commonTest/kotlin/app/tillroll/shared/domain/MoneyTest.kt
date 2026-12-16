package app.tillroll.shared.domain

import app.tillroll.shared.domain.Currency.EUR
import app.tillroll.shared.domain.Currency.USD
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MoneyTest {
    @Test
    fun parsesAndPrintsExactMinorUnits() {
        assertEquals(Money(174147, USD), Money.parse("1741.47", USD))
        assertEquals(Money(50, EUR), Money.parse("0.5", EUR))
        assertEquals(Money(-300, EUR), Money.parse("-3", EUR))
        assertEquals(Money(1, EUR), Money.parse("0.01", EUR))
        // 0.1 + 0.2 is 0.30000000000000004 in floating point; minor units add exactly.
        assertEquals(Money.parse("0.30", EUR), Money.parse("0.10", EUR) + Money.parse("0.20", EUR))
        assertEquals("1741.47", Money(174147, USD).toDecimal())
        assertEquals("-0.05", Money(-5, EUR).toDecimal())
        assertEquals("0.00", Money.zero(EUR).toDecimal())
        assertEquals("USD 1741.47", Money(174147, USD).toString())
        assertEquals("90071992547409.91", Money(Money.MAX_MINOR, EUR).toDecimal())
        assertEquals("-90071992547409.91", Money(-Money.MAX_MINOR, EUR).toDecimal())
    }

    @Test
    fun rejectsAnythingButAPlainDecimal() {
        for (bad in listOf("1,50", "1.505", "€1.50", "1 000.00", "", "-", ".5", "1.", "+1", "1e3", "NaN", "１.00")) {
            assertFailsWith<IllegalArgumentException>(bad) { Money.parse(bad, EUR) }
        }
    }

    @Test
    fun staysWithinTheJavaScriptSafeRange() {
        assertEquals(9_007_199_254_740_991, Money.MAX_MINOR)
        assertFailsWith<IllegalArgumentException> { Money(Money.MAX_MINOR + 1, EUR) }
        assertFailsWith<IllegalArgumentException> { Money(Long.MIN_VALUE, EUR) }
        assertFailsWith<IllegalArgumentException> { Money(Money.MAX_MINOR, EUR) + Money(1, EUR) }
        assertFailsWith<IllegalArgumentException> { Money(-Money.MAX_MINOR, EUR) - Money(1, EUR) }
        assertFailsWith<IllegalArgumentException> { Money.parse("90071992547409.92", EUR) }
        assertFailsWith<IllegalArgumentException> { Money.parse("99999999999999999", EUR) }
    }

    @Test
    fun neverMixesCurrencies() {
        assertFailsWith<IllegalArgumentException> { Money(100, EUR) + Money(100, USD) }
        assertFailsWith<IllegalArgumentException> { Money(100, EUR) - Money(100, USD) }
        assertEquals(Money(-100, USD), -Money(100, USD))
    }

    @Test
    fun totalsStaySeparatePerCurrency() {
        val totals =
            listOf(Money(3350, EUR), Money(174147, USD), Money(-125, EUR), Money(1, USD)).totals()
        assertEquals(mapOf(EUR to Money(3225, EUR), USD to Money(174148, USD)), totals)
        assertEquals(emptyMap(), emptyList<Money>().totals())
    }
}
