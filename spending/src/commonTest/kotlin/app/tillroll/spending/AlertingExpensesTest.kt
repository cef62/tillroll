package app.tillroll.spending

import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetId
import app.tillroll.shared.domain.BudgetRepository
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Source
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Instant

class AlertingExpensesTest {
    private val store = MemoryExpenses()
    private val budgets = MemoryBudgets(budget(eur("100"), groceries), budget(usd("50")))
    private val raised = mutableListOf<List<String>>()
    private val repo = AlertingExpenses(store, budgets) { list -> raised += list.map { it.budget.id.value } }

    @Test
    fun aSaveThatCrosses80PercentAlertsOnceAndTheNextSaveBelow100DoesNot() =
        runTest {
            repo.upsert(expense(eur("70"), groceries, id = "a"))
            repo.upsert(expense(eur("10"), groceries, id = "b"))
            repo.upsert(expense(eur("5"), groceries, id = "c"))
            repo.upsert(expense(eur("15"), groceries, id = "d"))
            assertEquals(listOf(listOf("b-groceries-EUR"), listOf("b-groceries-EUR")), raised)
        }

    @Test
    fun draftsAlertAndOtherCurrenciesAndCategoriesDoNot() =
        runTest {
            repo.upsert(expense(eur("90"), dining, id = "a"))
            repo.upsert(expense(eur("90"), groceries, status = ExpenseStatus.DRAFT, id = "b"))
            assertEquals(listOf(listOf("b-groceries-EUR")), raised)
        }

    @Test
    fun editingAnExpenseComparesAgainstItsOldAmount() =
        runTest {
            repo.upsert(expense(eur("79"), groceries, id = "a"))
            repo.upsert(expense(eur("79.50"), groceries, id = "a"))
            assertEquals(emptyList(), raised)
            repo.upsert(expense(eur("80"), groceries, id = "a"))
            assertEquals(listOf(listOf("b-groceries-EUR")), raised)
        }

    @Test
    fun anExpenseMovedIntoAMonthCountsThere() =
        runTest {
            val november = Occurrence(LocalDate(2026, 11, 30), null, rome)
            repo.upsert(expense(usd("45"), occurrence = november, id = "a"))
            assertEquals(listOf(listOf("b-all-USD")), raised)
            repo.upsert(expense(usd("45"), id = "a"))
            assertEquals(listOf(listOf("b-all-USD"), listOf("b-all-USD")), raised)
        }

    @Test
    fun aWriteThatLowersALevelReportsItSoItsAlertCanBeWithdrawn() =
        runTest {
            val lowered = mutableListOf<List<String>>()
            val repo = AlertingExpenses(store, budgets, onLowered = { l -> lowered += l.map { it.budget.id.value } }) {}
            repo.upsert(expense(eur("85"), groceries, id = "a"))
            // A scan save rolled back after its photo failed: the alert it raised no longer stands.
            repo.delete(ExpenseId("a"))
            assertEquals(listOf(listOf("b-groceries-EUR")), lowered)
            repo.upsert(expense(eur("10"), groceries, id = "b"))
            repo.delete(ExpenseId("b"))
            assertEquals(1, lowered.size)
        }

    @Test
    fun updateLeavesADeletedExpenseGoneAndAlertsLikeAnUpsert() =
        runTest {
            repo.upsert(expense(eur("90"), groceries, status = ExpenseStatus.DRAFT, id = "a"))
            repo.delete(ExpenseId("a"))
            assertEquals(false, repo.update(ExpenseId("a")) { it.copy(status = ExpenseStatus.CONFIRMED) })
            assertEquals(null, store.get(ExpenseId("a")))
            repo.upsert(expense(eur("70"), groceries, id = "b"))
            assertEquals(true, repo.update(ExpenseId("b")) { it.copy(amount = eur("85")) })
            assertEquals(false, repo.update(ExpenseId("b")) { null })
            assertEquals(listOf(listOf("b-groceries-EUR"), listOf("b-groceries-EUR")), raised)
        }

    @Test
    fun deletingARefundThatPushesSpendingBackOver80PercentAlerts() =
        runTest {
            repo.upsert(expense(eur("90"), groceries, id = "a"))
            repo.upsert(expense(eur("-20"), groceries, id = "refund"))
            repo.delete(ExpenseId("refund"))
            assertEquals(listOf(listOf("b-groceries-EUR"), listOf("b-groceries-EUR")), raised)
            assertEquals(null, store.get(ExpenseId("refund")))
            // Deleting what is not there changes nothing and alerts nothing.
            repo.delete(ExpenseId("missing"))
            assertEquals(2, raised.size)
        }

    @Test
    fun movingARefundToAnotherMonthAlertsInTheMonthItLeft() =
        runTest {
            repo.upsert(expense(eur("90"), groceries, id = "a"))
            repo.upsert(expense(eur("-20"), groceries, id = "refund"))
            val january = Occurrence(LocalDate(2027, 1, 5), null, rome)
            repo.upsert(expense(eur("-20"), groceries, occurrence = january, id = "refund"))
            assertEquals(listOf(listOf("b-groceries-EUR"), listOf("b-groceries-EUR")), raised)
        }

    @Test
    fun aFailingAlertNeverUndoesTheSave() =
        runTest {
            val failing = AlertingExpenses(store, budgets) { error("notifications off") }
            failing.upsert(expense(eur("100"), groceries, id = "a"))
            assertEquals(eur("100"), store.get(ExpenseId("a"))?.amount)
            budgets.failReads = true
            repo.upsert(expense(eur("200"), groceries, id = "b"))
            assertEquals(eur("200"), store.get(ExpenseId("b"))?.amount)
            assertEquals(emptyList(), raised)
        }
}

/** Expenses in memory; observeMonth reads the current state, as Room's first emission does. */
class MemoryExpenses : ExpenseRepository {
    private val byId = MutableStateFlow(emptyMap<ExpenseId, Expense>())

    override fun observeMonth(month: YearMonth): Flow<List<Expense>> =
        byId.map { all -> all.values.filter { it.occurrence.month == month } }

    override fun observeDrafts(): Flow<List<Expense>> =
        byId.map { all -> all.values.filter { it.status == ExpenseStatus.DRAFT } }

    override suspend fun get(id: ExpenseId) = byId.value[id]

    override suspend fun all() = byId.value.values.toList()

    override suspend fun withReminderFrom(from: LocalDate) = emptyList<Expense>()

    override suspend fun findBySourceRef(
        source: Source,
        ref: String,
    ) = null

    override suspend fun findNear(
        amount: Money,
        at: Instant,
        window: Duration,
    ) = emptyList<Expense>()

    override suspend fun upsert(expense: Expense) {
        byId.value += expense.id to expense
    }

    override suspend fun delete(id: ExpenseId) {
        byId.value -= id
    }
}

class MemoryBudgets(
    vararg initial: Budget,
) : BudgetRepository {
    private val list = initial.toList()
    var failReads = false

    override fun observeAll(): Flow<List<Budget>> =
        flow {
            check(!failReads) { "database closed" }
            emit(list)
        }

    override suspend fun upsert(budget: Budget) = error("not used")

    override suspend fun delete(id: BudgetId) = error("not used")
}
