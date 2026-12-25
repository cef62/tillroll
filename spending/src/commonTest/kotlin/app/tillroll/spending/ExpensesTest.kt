package app.tillroll.spending

import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.toMillis
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

class ExpensesTest {
    private val store = MemoryExpenses()
    private val id = ExpenseId("a")
    private val writes = AlertingExpenses(store, MemoryBudgets()) {}

    @Test
    fun observeExpenseFollowsEditsAMoveToAnotherMonthAndTheDelete() =
        runTest {
            store.upsert(expense(eur("10"), id = "a"))
            val seen = async { observeExpense(store, id).take(5).toList() }
            runCurrent()
            store.upsert(expense(eur("12"), id = "a"))
            runCurrent()
            store.upsert(expense(eur("12"), id = "a", occurrence = Occurrence(LocalDate(2027, 1, 3), null, rome)))
            runCurrent()
            store.upsert(expense(eur("13"), id = "a", occurrence = Occurrence(LocalDate(2027, 1, 3), null, rome)))
            runCurrent()
            store.delete(id)
            assertEquals(
                listOf("EUR 10.00", "EUR 12.00", "EUR 12.00 2027-01", "EUR 13.00 2027-01", "gone"),
                seen.await().map { e ->
                    e?.let { it.amount.toString() + if (it.occurrence.month.year == 2027) " 2027-01" else "" } ?: "gone"
                },
            )
        }

    @Test
    fun observeExpenseOfAMissingIdIsNullAndEnds() =
        runTest {
            assertEquals(listOf(null), observeExpense(store, id).toList())
        }

    @Test
    fun confirmDraftKeepsTheStoredCopyAndSetsThePickedCategory() =
        runTest {
            val draft = expense(eur("10"), groceries, status = ExpenseStatus.DRAFT, id = "a")
            store.upsert(draft)
            val now = Instant.parse("2026-12-11T09:30:00.123456Z")
            assertTrue(confirmDraft(writes, id, dining.id, now))
            val confirmed = store.get(id)!!
            assertEquals(ExpenseStatus.CONFIRMED, confirmed.status)
            assertEquals(dining.id, confirmed.categoryId)
            assertEquals(Instant.parse("2026-12-11T09:30:00.123Z"), confirmed.updatedAt)
            val expected = draft.copy(status = confirmed.status, categoryId = dining.id, updatedAt = now.toMillis())
            assertEquals(expected, confirmed)
            // Already confirmed: left alone, so a second tap cannot change the category.
            assertFalse(confirmDraft(writes, id, null, now))
            assertEquals(dining.id, store.get(id)!!.categoryId)
            assertFalse(confirmDraft(writes, ExpenseId("missing"), null, now))
        }

    @Test
    fun confirmDraftNeverPutsUpdatedAtBeforeTheStoredOne() =
        runTest {
            store.upsert(expense(eur("10"), status = ExpenseStatus.DRAFT, updatedAt = "2026-12-10T10:00:00Z", id = "a"))
            confirmDraft(writes, id, null, Instant.parse("2020-01-01T00:00:00Z"))
            assertEquals(Instant.parse("2026-12-10T10:00:00Z"), store.get(id)!!.updatedAt)
        }
}
