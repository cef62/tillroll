package app.tillroll.spending

import app.tillroll.shared.domain.ExpenseStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CategoryLearnerTest {
    private val categories = listOf(groceries, dining, travel)

    private fun learn(vararg expenses: app.tillroll.shared.domain.Expense) =
        CategoryLearner.learn(expenses.toList(), categories)

    @Test
    fun sameShopWrittenDifferentlyGetsTheLearnedCategory() {
        val learner = learn(expense(eur("10"), groceries, merchant = "Esselunga S.p.A. 0123"))
        assertEquals(groceries.id, learner.suggest("ESSELUNGA SPA"))
        assertEquals(groceries.id, learner.suggest("esselunga"))
        assertEquals(groceries.id, learner.suggest("  Esselunga — #77 "))
    }

    @Test
    fun theLatestEditWinsSoACorrectionSticks() {
        val learner =
            learn(
                expense(eur("10"), groceries, merchant = "Bar Centrale", updatedAt = "2026-12-01T10:00:00Z"),
                expense(eur("10"), groceries, merchant = "Bar Centrale", updatedAt = "2026-12-02T10:00:00Z"),
                expense(eur("10"), dining, merchant = "BAR CENTRALE", updatedAt = "2026-12-03T10:00:00Z"),
            )
        assertEquals(dining.id, learner.suggest("Bar Centrale"))
    }

    @Test
    fun inputOrderDoesNotChangeTheSuggestion() {
        val a = expense(eur("1"), groceries, merchant = "Shop", id = "a")
        val b = expense(eur("1"), dining, merchant = "Shop", id = "b")
        assertEquals(learn(a, b).suggest("Shop"), learn(b, a).suggest("Shop"))
    }

    @Test
    fun draftsDoNotTeach() {
        val learner = learn(expense(eur("10"), dining, merchant = "Bar", status = ExpenseStatus.DRAFT))
        assertNull(learner.suggest("Bar"))
    }

    @Test
    fun archivedCategoriesAreNeverSuggested() {
        val oldDining = dining.copy(archived = true)
        val learner =
            CategoryLearner.learn(
                listOf(
                    expense(eur("1"), groceries, merchant = "Bar", updatedAt = "2026-12-01T10:00:00Z"),
                    expense(eur("1"), oldDining, merchant = "Bar", updatedAt = "2026-12-05T10:00:00Z"),
                ),
                listOf(groceries, oldDining),
            )
        assertEquals(groceries.id, learner.suggest("Bar"))
    }

    @Test
    fun aShortNameMatchesALongerOneByItsFirstWord() {
        val learner = learn(expense(eur("10"), groceries, merchant = "ESSELUNGA VIA ROMA 12 MILANO"))
        assertEquals(groceries.id, learner.suggest("Esselunga"))
    }

    @Test
    fun theFirstWordDoesNotMatchWhenShopsStartingWithItDisagree() {
        val learner =
            learn(
                expense(eur("1"), dining, merchant = "Caffe Nero"),
                expense(eur("1"), groceries, merchant = "Caffe Market"),
            )
        assertNull(learner.suggest("Caffe Roma"))
        assertEquals(dining.id, learner.suggest("caffe nero"))
    }

    @Test
    fun cardTerminalPrefixIsIgnored() {
        val learner = learn(expense(eur("4.80"), dining, merchant = "Bar Centrale"))
        assertEquals(dining.id, learner.suggest("SumUp  *Bar Centrale"))
        assertEquals(dining.id, learner.suggest("SQ *BAR CENTRALE"))
    }

    @Test
    fun unknownOrNamelessShopsGetNoSuggestion() {
        val learner = learn(expense(eur("1"), dining, merchant = "Bar"))
        assertNull(learner.suggest("Hardware store"))
        assertNull(learner.suggest(""))
        assertNull(learner.suggest("1234 / 56"))
    }

    @Test
    fun shopKeyNormalises() {
        assertEquals("mcdonalds", shopKey("McDonald's #4021"))
        assertEquals("home depot", shopKey("The Home Depot, Inc."))
        assertEquals("caffè sport", shopKey("CAFFÈ SPORT S.R.L."))
        assertEquals("paypal", shopKey("PayPal"))
        assertNull(shopKey("S.r.l. 12"))
        assertNull(shopKey("SRL 0042"))
        assertEquals("spa", shopKey("Spa"))
        assertEquals("spa", shopKey("SumUp *Spa"))
        assertEquals("spa", shopKey("Spa #77"))
        assertNull(shopKey("S.r.l."))
        assertNull(shopKey("SumUp *Srl"))
        assertEquals("sumup", shopKey("SumUp"))
        assertNull(shopKey("PayPal *The Co"))
        assertNull(shopKey("1234 / 56"))
    }

    @Test
    fun clearingTheCategorySticks() {
        val learner =
            learn(
                expense(eur("1"), dining, merchant = "Bar X", updatedAt = "2026-12-01T10:00:00Z"),
                expense(eur("1"), null, merchant = "Bar X", updatedAt = "2026-12-05T10:00:00Z"),
            )
        assertNull(learner.suggest("Bar X"))
    }

    @Test
    fun aShopWithNoCategoryDoesNotBlockTheFirstWordMatch() {
        val learner =
            learn(
                expense(eur("1"), groceries, merchant = "Esselunga Via Roma", updatedAt = "2026-12-01T10:00:00Z"),
                expense(eur("1"), null, merchant = "Esselunga", updatedAt = "2026-12-02T10:00:00Z"),
            )
        assertEquals(groceries.id, learner.suggest("Esselunga Milano"))
        assertNull(learner.suggest("Esselunga"))
    }

    @Test
    fun articlesAndShortWordsDoNotMatchByFirstWord() {
        val learner =
            learn(
                expense(eur("1"), groceries, merchant = "La Rinascente"),
                expense(eur("1"), groceries, merchant = "H&M"),
            )
        assertNull(learner.suggest("La Piadineria"))
        assertNull(learner.suggest("H Mart"))
        assertEquals(groceries.id, learner.suggest("la rinascente"))
    }
}
