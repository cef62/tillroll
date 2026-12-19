package app.tillroll.spending

import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Occurrence
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

class BudgetsTest {
    private val december = YearMonth(2026, 12)

    private fun level(
        spent: String,
        limit: String,
    ) = BudgetStatus(budget(eur(limit)), eur(spent)).level

    @Test
    fun alertLevelsAt80And100Percent() {
        assertEquals(AlertLevel.NONE, level("319.99", "400"))
        assertEquals(AlertLevel.NEAR, level("320.00", "400"))
        assertEquals(AlertLevel.NEAR, level("399.99", "400"))
        assertEquals(AlertLevel.OVER, level("400.00", "400"))
        assertEquals(AlertLevel.OVER, level("1000", "400"))
        // 80 % of one cent is not a whole cent: only a full cent reaches it.
        assertEquals(AlertLevel.NONE, level("0", "0.01"))
        assertEquals(AlertLevel.OVER, level("0.01", "0.01"))
    }

    @Test
    fun percentRoundsDownAndNeverGoesNegative() {
        assertEquals(79, BudgetStatus(budget(eur("400")), eur("319.99")).percent)
        assertEquals(250, BudgetStatus(budget(eur("400")), eur("1000")).percent)
        assertEquals(0, BudgetStatus(budget(eur("400")), eur("-25")).percent)
    }

    @Test
    fun largestAmountsDoNotOverflow() {
        val max =
            app.tillroll.shared.domain
                .Money(app.tillroll.shared.domain.Money.MAX_MINOR, eur("0").currency)
        val status = BudgetStatus(budget(max), max)
        assertEquals(AlertLevel.OVER, status.level)
        assertEquals(100, status.percent)
    }

    @Test
    fun eachCurrencyCountsOnlyItsOwnSpending() {
        val statuses =
            budgetStatuses(
                december,
                listOf(expense(eur("30")), expense(usd("1741.47")), expense(eur("12.50"))),
                listOf(budget(eur("100")), budget(usd("2000"))),
            )
        assertEquals(listOf(eur("42.50"), usd("1741.47")), statuses.map { it.spent })
    }

    @Test
    fun aCategoryLimitCountsItsCategoryAndAnOverallLimitCountsAll() {
        val expenses = listOf(expense(eur("30"), groceries), expense(eur("20"), dining), expense(eur("5")))
        val statuses = budgetStatuses(december, expenses, listOf(budget(eur("100"), groceries), budget(eur("100"))))
        assertEquals(listOf(eur("30"), eur("55")), statuses.map { it.spent })
    }

    @Test
    fun draftsCountAndRefundsReduce() {
        val expenses =
            listOf(
                expense(eur("50"), groceries, status = ExpenseStatus.DRAFT),
                expense(eur("-20"), groceries),
            )
        assertEquals(
            eur("30"),
            budgetStatuses(december, expenses, listOf(budget(eur("100"), groceries))).single().spent,
        )
    }

    @Test
    fun aLimitWithNoSpendingIsAtZero() {
        val status = budgetStatuses(december, emptyList(), listOf(budget(usd("50")))).single()
        assertEquals(usd("0"), status.spent)
        assertEquals(AlertLevel.NONE, status.level)
    }

    @Test
    fun monthComesFromThePurchaseDateAtThePlaceOfPurchase() {
        // 21:30 on 31 December in New York is already 1 January in Rome: it stays in December.
        val newYearsEveInNewYork = Occurrence.of(Instant.parse("2027-01-01T02:30:00Z"), newYork)
        // 00:30 on 1 January in Rome is still 31 December in UTC: it belongs to January.
        val newYearInRome = Occurrence.of(LocalDate(2027, 1, 1), LocalTime(0, 30), rome)
        val lastDay = Occurrence(LocalDate(2026, 12, 31), null, rome)
        val firstDay = Occurrence(LocalDate(2026, 12, 1), null, rome)
        val november = Occurrence(LocalDate(2026, 11, 30), null, rome)
        val expenses =
            listOf(
                expense(usd("10"), occurrence = newYearsEveInNewYork),
                expense(eur("1"), occurrence = newYearInRome),
                expense(eur("2"), occurrence = lastDay),
                expense(eur("4"), occurrence = firstDay),
                expense(eur("8"), occurrence = november),
            )
        val budgets = listOf(budget(eur("100")), budget(usd("100")))
        assertEquals(listOf(eur("6"), usd("10")), budgetStatuses(december, expenses, budgets).map { it.spent })
        assertEquals(
            listOf(eur("1"), usd("0")),
            budgetStatuses(YearMonth(2027, 1), expenses, budgets).map { it.spent },
        )
        assertEquals(
            listOf(eur("8"), usd("0")),
            budgetStatuses(YearMonth(2026, 11), expenses, budgets).map { it.spent },
        )
    }

    @Test
    fun leapDayBelongsToFebruary() {
        val leapDay = expense(eur("29"), occurrence = Occurrence(LocalDate(2028, 2, 29), null, rome))
        val march = expense(eur("1"), occurrence = Occurrence(LocalDate(2028, 3, 1), null, rome))
        val statuses = budgetStatuses(YearMonth(2028, 2), listOf(leapDay, march), listOf(budget(eur("100"))))
        assertEquals(eur("29"), statuses.single().spent)
    }

    @Test
    fun alertsRiseOnceAndNotAgainAtTheSameLevel() {
        val limit = budget(eur("100"), groceries)
        val other = budget(eur("100"), dining)

        fun at(
            spent: String,
            b: app.tillroll.shared.domain.Budget = limit,
        ) = BudgetStatus(b, eur(spent))

        assertEquals(listOf(at("80")), raisedAlerts(listOf(at("79.99")), listOf(at("80"))))
        assertEquals(emptyList(), raisedAlerts(listOf(at("80")), listOf(at("95"))))
        assertEquals(listOf(at("100")), raisedAlerts(listOf(at("95")), listOf(at("100"))))
        assertEquals(listOf(at("120")), raisedAlerts(listOf(at("10")), listOf(at("120"))))
        assertEquals(emptyList(), raisedAlerts(listOf(at("120")), listOf(at("50"))))
        // A limit set when spending is already past 80 % alerts at once; one below it does not.
        assertEquals(listOf(at("90", other)), raisedAlerts(emptyList(), listOf(at("90", other), at("10"))))
    }
}

class LimitSaveTest {
    private val food = budget(eur("400"), groceries, id = "food")
    private val all = budget(eur("2000"), id = "all")
    private val budgets = listOf(food, all)

    @Test
    fun aNewLimitGetsANewBudget() {
        val (save, delete) = limitSave(budgets, null, dining.id, eur("150"))
        assertEquals(dining.id, save.categoryId)
        assertEquals(eur("150"), save.monthlyLimit)
        assertTrue(save.id != food.id && save.id != all.id)
        assertEquals(null, delete)
    }

    @Test
    fun aNewLimitForAnExistingCategoryAndCurrencyUpdatesIt() {
        assertEquals(food.copy(monthlyLimit = eur("500")) to null, limitSave(budgets, null, groceries.id, eur("500")))
    }

    @Test
    fun theSameCategoryInAnotherCurrencyIsASeparateLimit() {
        val (save, _) = limitSave(budgets, null, groceries.id, usd("300"))
        assertTrue(save.id != food.id)
    }

    @Test
    fun editingKeepsTheId() {
        assertEquals(
            food.copy(monthlyLimit = eur("450")) to null,
            limitSave(budgets, food.id, groceries.id, eur("450")),
        )
        assertEquals(
            app.tillroll.shared.domain
                .Budget(food.id, dining.id, eur("450")) to null,
            limitSave(budgets, food.id, dining.id, eur("450")),
        )
    }

    @Test
    fun movingALimitOntoAnotherOneMergesThem() {
        assertEquals(all.copy(monthlyLimit = eur("999")) to food.id, limitSave(budgets, food.id, null, eur("999")))
    }
}
