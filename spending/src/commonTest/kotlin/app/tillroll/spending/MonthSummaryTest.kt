package app.tillroll.spending

import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Occurrence
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MonthSummaryTest {
    private val december = YearMonth(2026, 12)
    private val categories = listOf(groceries, dining, travel)

    @Test
    fun totalsStayPerCurrencyInCurrencyOrder() {
        val summary =
            MonthSummary.of(
                december,
                listOf(expense(usd("20")), expense(eur("10")), expense(eur("5")), expense(usd("1"))),
                categories,
                emptyList(),
            )
        assertEquals(listOf(eur("15"), usd("21")), summary.currencies.map { it.total })
        assertEquals(listOf(2, 2), summary.currencies.map { it.count })
    }

    @Test
    fun barsAreLargestFirstWithNoCategoryLastAmongEquals() {
        val summary =
            MonthSummary.of(
                december,
                listOf(
                    expense(eur("10"), dining),
                    expense(eur("40"), groceries),
                    expense(eur("10")),
                    expense(eur("15"), groceries),
                ),
                categories,
                emptyList(),
            )
        val rows = summary.currencies.single().categories
        assertEquals(listOf(groceries, dining, null), rows.map { it.category })
        assertEquals(listOf(eur("55"), eur("10"), eur("10")), rows.map { it.spent })
    }

    @Test
    fun aLimitedCategoryWithNoSpendingShowsAtZeroWithItsLimit() {
        val summary =
            MonthSummary.of(
                december,
                listOf(expense(eur("10"), dining)),
                categories,
                listOf(budget(eur("200"), travel)),
            )
        val travelRow =
            summary.currencies
                .single()
                .categories
                .single { it.category == travel }
        assertEquals(eur("0"), travelRow.spent)
        assertEquals(eur("200"), travelRow.budget?.limit)
        assertNull(
            summary.currencies
                .single()
                .categories
                .single { it.category == dining }
                .budget,
        )
    }

    @Test
    fun aCurrencyWithOnlyALimitStillAppears() {
        val summary = MonthSummary.of(december, listOf(expense(eur("10"))), categories, listOf(budget(usd("500"))))
        assertEquals(listOf(eur("10"), usd("0")), summary.currencies.map { it.total })
        assertEquals(usd("500"), summary.currencies[1].overall?.limit)
    }

    @Test
    fun theSameCategoryHasSeparateBarsAndLimitsPerCurrency() {
        val summary =
            MonthSummary.of(
                december,
                listOf(expense(eur("90"), groceries), expense(usd("30"), groceries)),
                categories,
                listOf(budget(eur("100"), groceries), budget(usd("300"), groceries)),
            )
        val (eurRow, usdRow) = summary.currencies.map { it.categories.single() }
        assertEquals(AlertLevel.NEAR, eurRow.budget?.level)
        assertEquals(AlertLevel.NONE, usdRow.budget?.level)
        assertEquals(usd("30"), usdRow.spent)
    }

    @Test
    fun otherMonthsAreLeftOut() {
        val november = Occurrence(LocalDate(2026, 11, 30), null, rome)
        val summary =
            MonthSummary.of(december, listOf(expense(eur("10"), occurrence = november)), categories, emptyList())
        assertEquals(emptyList(), summary.currencies)
    }

    @Test
    fun anUnknownCategoryIdCountsAsNoCategory() {
        val orphan = expense(eur("7")).copy(categoryId = CategoryId("gone"))
        val summary = MonthSummary.of(december, listOf(orphan, expense(eur("3"))), categories, emptyList())
        val row =
            summary.currencies
                .single()
                .categories
                .single()
        assertNull(row.category)
        assertEquals(eur("10"), row.spent)
    }

    @Test
    fun alertsListOverLimitFirst() {
        val summary =
            MonthSummary.of(
                december,
                listOf(expense(eur("85"), groceries), expense(eur("120"), dining), expense(eur("10"), travel)),
                categories,
                listOf(budget(eur("100"), groceries), budget(eur("100"), dining), budget(eur("100"), travel)),
            )
        assertEquals(listOf(dining.id, groceries.id), summary.alerts.map { it.budget.categoryId })
        assertEquals(listOf(AlertLevel.OVER, AlertLevel.NEAR), summary.alerts.map { it.level })
    }
}
