package app.tillroll.android.ui

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetId
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Source
import app.tillroll.shared.ui.theme.TillrollTheme
import app.tillroll.spending.MonthSummary
import app.tillroll.spending.budgetStatuses
import app.tillroll.spending.ui.LimitsScreen
import app.tillroll.spending.ui.MonthScreen
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Instant

/** Step 2C screens with invented demo data: screenshots light and dark, accessibility, and the limit dialog. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class SpendingScreensTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun monthLight() = month(dark = false)

    @Test
    fun monthDark() = month(dark = true)

    @Test
    fun monthEmpty() {
        compose.setContent {
            TillrollTheme {
                MonthScreen(
                    MonthSummary(YearMonth(2027, 1), emptyList(), emptyList()),
                    Demo.categories,
                    {},
                    {},
                )
            }
        }
        compose.onNodeWithText("No spending in January 2027").assertExists()
        compose.onRoot().captureRoboImage(screenshot("month_empty_light"))
        compose.assertAccessible(minClickables = 2)
    }

    @Test
    fun budgetsLight() = budgets(dark = false)

    @Test
    fun budgetsDark() = budgets(dark = true)

    @Test
    fun monthButtonsMoveTheMonth() {
        var moves = 0
        compose.setContent {
            TillrollTheme {
                MonthScreen(
                    Demo.summary,
                    Demo.categories,
                    { moves-- },
                    { moves += 10 },
                )
            }
        }
        compose.onNodeWithContentDescription("Previous month").performClick()
        compose.onNodeWithContentDescription("Next month").performClick()
        assertEquals(9, moves)
    }

    @Test
    fun settingALimitPassesTheTypedAmount() {
        val saved = mutableListOf<Triple<BudgetId?, CategoryId?, Money>>()
        compose.setContent {
            TillrollTheme {
                LimitsScreen(
                    Demo.month,
                    emptyList(),
                    Demo.categories,
                    { b, c, m -> saved += Triple(b, c, m) },
                    {},
                    { _, _ -> },
                    {},
                )
            }
        }
        stopTheClock()
        compose.onNodeWithContentDescription("Set limit").performClick()
        frames()
        compose.onNode(hasText("Dining") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("USD").performClick()
        compose.onNodeWithText("Monthly limit").performTextInput("99,50")
        frames()
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf(Triple(null, Demo.dining.id, Money(9950, Currency.USD))), saved)
    }

    @Test
    fun addingACategoryPassesItsName() {
        val saved = mutableListOf<Pair<Category?, String>>()
        compose.setContent {
            TillrollTheme {
                LimitsScreen(
                    Demo.month,
                    emptyList(),
                    Demo.categories,
                    { _, _, _ -> },
                    {},
                    { c, n -> saved += c to n },
                    {},
                )
            }
        }
        stopTheClock()
        compose.onNodeWithText("Add category").performClick()
        frames()
        compose.onNodeWithText("Name").performTextInput("  Pets ")
        frames()
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf<Pair<Category?, String>>(null to "Pets"), saved)
    }

    // A dialog and a focused text field run endless animations (window and cursor blink), so Compose never idles
    // with the auto-advancing test clock (AppNotIdleException). Drive the clock by hand instead.
    private fun stopTheClock() {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun frames() = compose.mainClock.advanceTimeBy(1_000)

    private fun month(dark: Boolean) {
        compose.setContent { TillrollTheme(darkTheme = dark) { MonthScreen(Demo.summary, Demo.categories, {}, {}) } }
        compose.onNodeWithText("Dining: over the limit, €212.40 of €200.00").assertExists()
        compose.onRoot().captureRoboImage(screenshot(if (dark) "month_dark" else "month_light"))
        compose.assertAccessible(minClickables = 2)
    }

    private fun budgets(dark: Boolean) {
        compose.setContent {
            TillrollTheme(darkTheme = dark) {
                LimitsScreen(Demo.month, Demo.statuses, Demo.categories, { _, _, _ -> }, {}, { _, _ -> }, {})
            }
        }
        compose.onRoot().captureRoboImage(screenshot(if (dark) "budgets_limits_dark" else "budgets_limits_light"))
        compose.assertAccessible(minClickables = 4)
    }
}

/** Invented demo month: euro spending at home, a dollar trip, limits near and over. No real data. */
private object Demo {
    val month = YearMonth(2026, 12)
    private val rome = TimeZone.of("Europe/Rome")
    private val newYork = TimeZone.of("America/New_York")

    val groceries = Category(CategoryId("groceries"), "Groceries", 0xFF2E7D32, archived = false)
    val dining = Category(CategoryId("dining"), "Dining", 0xFFC62828, archived = false)
    val transport = Category(CategoryId("transport"), "Transport", 0xFF1565C0, archived = false)
    val travel = Category(CategoryId("travel"), "Travel", 0xFF6A1B9A, archived = false)
    val categories = listOf(groceries, dining, transport, travel)

    private var n = 0

    private fun spend(
        decimal: String,
        currency: Currency,
        category: Category?,
        day: Int,
        zone: TimeZone = rome,
    ) = Expense(
        id = ExpenseId("demo-${n++}"),
        amount = Money.parse(decimal, currency),
        converted = null,
        occurrence = Occurrence(LocalDate(2026, 12, day), null, zone),
        merchant = "Demo shop",
        categoryId = category?.id,
        accountId = null,
        source = Source.MANUAL,
        sourceRef = null,
        status = ExpenseStatus.CONFIRMED,
        note = "",
        reimbursement = null,
        returnBy = null,
        warrantyUntil = null,
        createdAt = Instant.parse("2026-12-01T09:00:00Z"),
        updatedAt = Instant.parse("2026-12-01T09:00:00Z"),
    )

    private val expenses =
        listOf(
            spend("86.20", Currency.EUR, groceries, 2),
            spend("142.75", Currency.EUR, groceries, 9),
            spend("112.40", Currency.EUR, dining, 5),
            spend("100.00", Currency.EUR, dining, 12),
            spend("39.00", Currency.EUR, transport, 3),
            spend("18.30", Currency.EUR, null, 8),
            spend("1741.47", Currency.USD, travel, 14, newYork),
            spend("64.12", Currency.USD, dining, 15, newYork),
            spend("23.50", Currency.USD, transport, 15, newYork),
        )

    private val budgets =
        listOf(
            Budget(BudgetId("all-eur"), null, Money.parse("1000", Currency.EUR)),
            Budget(BudgetId("groceries-eur"), groceries.id, Money.parse("280", Currency.EUR)),
            Budget(BudgetId("dining-eur"), dining.id, Money.parse("200", Currency.EUR)),
            Budget(BudgetId("travel-usd"), travel.id, Money.parse("2500", Currency.USD)),
        )

    val summary = MonthSummary.of(month, expenses, categories, budgets)
    val statuses = budgetStatuses(month, expenses, budgets)
}
