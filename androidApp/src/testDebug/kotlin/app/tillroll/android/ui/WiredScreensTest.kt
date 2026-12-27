package app.tillroll.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountId
import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentKind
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
import app.tillroll.shared.domain.Reimbursement
import app.tillroll.shared.domain.ReimbursementStatus
import app.tillroll.shared.domain.Source
import app.tillroll.shared.ui.AppSlots
import app.tillroll.shared.ui.TillrollApp
import app.tillroll.shared.ui.navigation.Navigator
import app.tillroll.shared.ui.navigation.Route
import app.tillroll.shared.ui.navigation.Tab
import app.tillroll.shared.ui.screens.BackupResult
import app.tillroll.shared.ui.screens.BackupScreen
import app.tillroll.shared.ui.screens.BackupUi
import app.tillroll.shared.ui.theme.TillrollTheme
import app.tillroll.spending.AlertingExpenses
import app.tillroll.spending.BudgetStatus
import app.tillroll.spending.ui.ExpenseDetailRoute
import app.tillroll.spending.ui.ExpenseDetailScreen
import app.tillroll.spending.ui.ExpensesRoute
import app.tillroll.spending.ui.LimitsRoute
import app.tillroll.spending.ui.OverviewRoute
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Instant

/**
 * Every tab and the expense screens wired to a store (in memory here), light and dark, with invented demo data:
 * screenshots and the accessibility checks (step 2Z, ADR 0150).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class WiredScreensTest(
    private val name: String,
    private val stack: List<Route>,
    private val dark: Boolean,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun screen() {
        val demo = WiredDemo()
        compose.setContent { TillrollTheme(darkTheme = dark) { TillrollApp(Navigator(stack), slots = demo.slots) } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(screenshot(name))
        compose.assertAccessible()
    }

    companion object {
        private val screens: List<Pair<String, List<Route>>> =
            listOf(
                "wired_overview" to listOf(Route.Overview),
                "wired_expenses" to listOf(Route.Overview, Route.Expenses),
                "wired_budgets" to listOf(Route.Overview, Route.Budgets),
                "wired_draft" to listOf(Route.Overview, Route.Expenses, Route.ExpenseDetail(WiredDemo.DRAFT)),
                "wired_expense" to listOf(Route.Overview, Route.Expenses, Route.ExpenseDetail(WiredDemo.WORK)),
            )

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun parameters(): List<Array<Any>> =
            screens.flatMap { (name, stack) ->
                listOf(arrayOf<Any>("${name}_light", stack, false), arrayOf<Any>("${name}_dark", stack, true))
            }
    }
}

/** The flow a trip day needs: a captured draft is confirmed with a category, counts and alerts. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class WiredFlowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aDraftConfirmedWithACategoryCountsInTheDashboardAndAlertsOnce() {
        val demo = WiredDemo()
        val navigator = Navigator(listOf(Route.Overview, Route.Expenses))
        compose.setContent { TillrollTheme { TillrollApp(navigator, slots = demo.slots) } }
        compose.onNodeWithText("To confirm").assertExists()
        compose.onNodeWithText("Bottega Verdi").performClick()
        compose.onNodeWithText("Groceries").performScrollTo().performClick()
        compose.onNodeWithText("Confirm").performScrollTo().performClick()
        compose.waitForIdle()
        val saved =
            demo.store.expenseRows.value
                .getValue(ExpenseId(WiredDemo.DRAFT))
        assertEquals(ExpenseStatus.CONFIRMED, saved.status)
        assertEquals(CategoryId("groceries"), saved.categoryId)
        assertEquals(listOf("groceries-eur"), demo.alerts.map { it.budget.id.value })
        // The confirmed expense now shows its category instead of the confirm card.
        compose.onNodeWithText("Confirm").assertDoesNotExist()
        navigator.backFrom(navigator.current)
        navigator.select(Tab.Overview)
        compose.waitForIdle()
        compose.onNodeWithText("Groceries: 82% of the €100.00 limit used").assertExists()
    }

    @Test
    fun aTapOnACategoryWinsOverASuggestionThatLoadsLaterAndConfirmWaitsForIt() {
        val demo = WiredDemo()
        val draft =
            demo.store.expenseRows.value
                .getValue(ExpenseId(WiredDemo.DRAFT))
        val categories =
            demo.store.categoryRows.value.values
                .sortedBy { it.name }
        var suggestion by mutableStateOf<CategoryId?>(null)
        var ready by mutableStateOf(false)
        val confirmed = mutableListOf<CategoryId?>()
        compose.setContent {
            TillrollTheme {
                ExpenseDetailScreen(
                    draft,
                    categories,
                    null,
                    emptyList(),
                    suggestion,
                    {},
                    {},
                    { confirmed += it },
                    {},
                    suggestionReady = ready,
                )
            }
        }
        compose.onNodeWithText("Confirm").assertIsNotEnabled()
        compose.onNodeWithText("Travel").performClick()
        suggestion = CategoryId("groceries")
        ready = true
        compose.waitForIdle()
        compose.onNodeWithText("Confirm").assertIsEnabled().performClick()
        assertEquals(listOf<CategoryId?>(CategoryId("travel")), confirmed)
    }

    @Test
    fun backupScreenStates() {
        compose.setContent {
            TillrollTheme {
                val exported = BackupResult.Exported(42, listOf("2026/12/x.json"))
                BackupScreen(BackupUi(folder = "Tillroll", canExport = true, result = exported)) {}
            }
        }
        compose.onNodeWithText("Tillroll").assertExists()
        compose.onNodeWithText("Exported 42 expenses. 1 file could not be used: 2026/12/x.json.").assertExists()
        compose.onRoot().captureRoboImage(screenshot("backup_exported_light"))
        compose.assertAccessible(minClickables = 3)
    }

    @Test
    fun backupScreenWhenTheKeyIsLost() {
        compose.setContent {
            TillrollTheme(darkTheme = true) { BackupScreen(BackupUi(folder = "Tillroll", keyLost = true)) {} }
        }
        compose.onNodeWithText("Your data is not open, so there is nothing to export").assertExists()
        compose.onRoot().captureRoboImage(screenshot("backup_key_lost_dark"))
        compose.assertAccessible(minClickables = 3)
    }
}

/** Invented demo data in memory, wired into the shell like MainActivity does. No real purchases. */
class WiredDemo {
    private val rome = TimeZone.of("Europe/Rome")
    private val newYork = TimeZone.of("America/New_York")
    private val created = Instant.parse("2026-12-01T09:00:00Z")

    private val groceries = Category(CategoryId("groceries"), "Groceries", null, archived = false)
    private val dining = Category(CategoryId("dining"), "Dining", null, archived = false)
    private val travel = Category(CategoryId("travel"), "Travel", null, archived = false)
    private val card = Account(AccountId("card"), "Blue card", AccountKind.CARD, Currency.EUR, "blu", archived = false)

    private fun expense(
        id: String,
        amount: Money,
        category: Category?,
        day: Int,
        merchant: String,
        zone: TimeZone = rome,
        status: ExpenseStatus = ExpenseStatus.CONFIRMED,
        source: Source = Source.MANUAL,
        converted: Money? = null,
        reimbursement: Reimbursement? = null,
    ) = Expense(
        id = ExpenseId(id),
        amount = amount,
        converted = converted,
        occurrence = Occurrence(LocalDate(2026, 12, day), null, zone),
        merchant = merchant,
        categoryId = category?.id,
        accountId = card.id.takeIf { source == Source.GOOGLE_PAY || reimbursement != null },
        source = source,
        sourceRef = if (source == Source.GOOGLE_PAY) "wallet:demo:$id" else null,
        status = status,
        note = if (reimbursement != null) "Conference dinner" else "",
        reimbursement = reimbursement,
        returnBy = null,
        warrantyUntil = null,
        createdAt = created,
        updatedAt = created,
    )

    val store =
        MemoryRepositories(
            expenses =
                listOf(
                    expense("e1", Money.parse("70.00", Currency.EUR), groceries, 3, "Mercato Centrale"),
                    expense("e2", Money.parse("28.40", Currency.EUR), dining, 6, "Trattoria Sole"),
                    expense(
                        DRAFT,
                        Money.parse("12.50", Currency.EUR),
                        null,
                        14,
                        "Bottega Verdi",
                        status = ExpenseStatus.DRAFT,
                        source = Source.GOOGLE_PAY,
                    ),
                    expense(
                        WORK,
                        Money.parse("64.12", Currency.USD),
                        dining,
                        10,
                        "Harbor Grill",
                        zone = newYork,
                        converted = Money.parse("61.03", Currency.EUR),
                        reimbursement = Reimbursement(ReimbursementStatus.TO_CLAIM, null),
                    ),
                    expense("e5", Money.parse("412.00", Currency.USD), travel, 9, "Airline", zone = newYork),
                ),
            categories = listOf(groceries, dining, travel),
            budgets = listOf(Budget(BudgetId("groceries-eur"), groceries.id, Money.parse("100", Currency.EUR))),
            accounts = listOf(card),
            attachments =
                listOf(
                    Attachment(
                        AttachmentId("a1"),
                        ExpenseId(WORK),
                        AttachmentKind.RECEIPT,
                        "image/jpeg",
                        1234,
                        "0".repeat(64),
                        created,
                    ),
                ),
        )

    val alerts = mutableListOf<BudgetStatus>()
    private val expenses = AlertingExpenses(store.expenses, store.budgets) { alerts += it }

    // Writes run at once, so a test sees them without waiting on a dispatcher.
    private val writes = CoroutineScope(Dispatchers.Unconfined)
    private val today = LocalDate(2026, 12, 16)

    val slots =
        AppSlots(
            overview = { OverviewRoute(today, expenses, store.categories, store.budgets) },
            expenses = { onOpen, onAdd, onScan ->
                ExpensesRoute(today, expenses, store.categories, { onOpen(it.value) }, onAdd, onScan)
            },
            budgets = { LimitsRoute(today, expenses, store.categories, store.budgets, writes) },
            expenseDetail = { id, onEdit, onClose -> Detail(id, onEdit, onClose) },
        )

    @Composable
    private fun Detail(
        id: String,
        onEdit: () -> Unit,
        onClose: () -> Unit,
    ) = ExpenseDetailRoute(
        ExpenseId(id),
        expenses,
        store.attachments,
        store.categories,
        store.accounts,
        writes,
        { _, _, _, _ -> demoPreview() },
        onEdit,
        onClose,
    )

    companion object {
        const val DRAFT = "draft-1"
        const val WORK = "work-1"
    }
}
