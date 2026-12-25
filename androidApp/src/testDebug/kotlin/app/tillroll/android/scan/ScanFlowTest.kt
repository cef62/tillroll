package app.tillroll.android.scan

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import app.tillroll.android.ui.PHONE
import app.tillroll.scan.ScannedReceipt
import app.tillroll.scan.ui.ScanFlow
import app.tillroll.shared.App
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Source
import app.tillroll.shared.ui.AppSlots
import app.tillroll.shared.ui.TillrollApp
import app.tillroll.shared.ui.lock.AppLock
import app.tillroll.shared.ui.lock.FixedAppLock
import app.tillroll.shared.ui.lock.LockState
import app.tillroll.shared.ui.navigation.Navigator
import app.tillroll.shared.ui.navigation.Route
import app.tillroll.shared.ui.theme.TillrollTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Step 2B gate, "UI test of the full flow": Expenses → Scan receipt → scanner (fake) → pre-filled form → linked to
 * the Google Pay draft → Save → back on Expenses, with the store changed as the user chose.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class ScanFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val expenses = FakeExpenses(DRAFT)
    private val attachments = FakeAttachments()
    private val categories = FakeCategories(BAR, FOOD)
    private val accounts = FakeAccounts()
    private val navigator = Navigator(listOf(Route.Overview, Route.Expenses))

    private fun start(
        scanned: ScannedReceipt? = SCANNED,
        failAfterFirst: Boolean = false,
        suggestion: CategoryId? = null,
    ): FakeScanner {
        val scanner = FakeScanner(scanned, failAfterFirst)
        compose.setContent {
            TillrollTheme {
                TillrollApp(navigator, slots = AppSlots(scan = { onClose -> flow(scanner, onClose, suggestion) }))
            }
        }
        compose.onNodeWithContentDescription("Scan receipt").performClick()
        return scanner
    }

    @Composable
    private fun flow(
        scanner: FakeScanner,
        onClose: () -> Unit,
        suggestion: CategoryId? = null,
    ) = ScanFlow(
        scanner,
        expenses,
        attachments,
        categories,
        accounts,
        suggest = { suggestion },
        onClose = onClose,
        now = { NOW },
        zone = ROME,
    )

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label, substring = true))

    @Test
    fun scanIsPrefilledLinkedToTheDraftAndSaved() {
        start()
        compose.onNodeWithText("Confirm receipt").assertExists()
        field("Amount").assert(hasText("23.45"))
        field("Date").assert(hasText("2026-12-08"))
        field("Time").assert(hasText("15:32"))
        field("Shop").assert(hasText("BOTTEGA VERDI"))
        compose.onNodeWithText("Matches a Google Pay payment").performScrollTo().assertExists()
        compose.onNodeWithText("SumUp *Bottega Verdi").assertExists()
        compose.onNodeWithText("Attach to this payment").assertIsOn()

        field("Shop").performTextReplacement("Bottega Verdi")
        compose.onNodeWithText("Save").performScrollTo().performClick()

        compose.onNodeWithText("No expenses yet").assertExists()
        compose.runOnIdle {
            assertEquals(Route.Expenses, navigator.current)
            val saved = expenses.byId.values.single()
            assertEquals(DRAFT.id, saved.id)
            assertEquals(Source.GOOGLE_PAY, saved.source)
            assertEquals(ExpenseStatus.CONFIRMED, saved.status)
            assertEquals("Bottega Verdi", saved.merchant)
            val receipt = attachments.stored.values.single()
            assertEquals(DRAFT.id, receipt.expenseId)
            assertEquals(AttachmentKind.RECEIPT, receipt.kind)
        }
    }

    @Test
    fun unlinkingSavesANewScanExpenseAndLeavesTheDraft() {
        start()
        compose.onNodeWithText("Attach to this payment").performScrollTo().performClick()
        compose.onNodeWithText("Attach to this payment").assertIsOff()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.onNodeWithText("No expenses yet").assertExists()
        compose.runOnIdle {
            assertEquals(ExpenseStatus.DRAFT, expenses.byId.getValue(DRAFT.id).status)
            val scan = expenses.byId.values.single { it.id != DRAFT.id }
            assertEquals(Source.SCAN, scan.source)
            assertEquals(
                scan.id,
                attachments.stored.values
                    .single()
                    .expenseId,
            )
        }
    }

    @Test
    fun editingTheAmountDropsTheLinkAndRestoringItFindsThePaymentAgain() {
        start()
        compose.onNodeWithText("Matches a Google Pay payment").performScrollTo().assertExists()
        field("Amount").performTextReplacement("23.46")
        compose.onNodeWithText("No Google Pay payment", substring = true).performScrollTo().assertExists()
        field("Amount").performTextReplacement("23,45")
        compose.onNodeWithText("Matches a Google Pay payment").performScrollTo().assertExists()
    }

    @Test
    fun saveOnAnInvalidFormSavesNothingAndShowsWhy() {
        start()
        field("Amount").performTextReplacement("")
        compose.onNodeWithText("Enter the amount paid, like 23.45").assertExists()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.onNodeWithText("Confirm receipt").assertExists()
        compose.runOnIdle {
            assertEquals(listOf(DRAFT), expenses.byId.values.toList())
            assertEquals(0, attachments.stored.size)
        }
    }

    // Review round 1 (PR 26): a failed rescan showed "Could not save".
    @Test
    fun aFailedRescanKeepsTheReceiptAndSaysSo() {
        start(failAfterFirst = true)
        compose.onNodeWithText("Scan again").performScrollTo().performClick()
        compose.onNodeWithText("The new scan could not be read", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("Could not save", substring = true).assertDoesNotExist()
        field("Amount").assert(hasText("23.45"))
    }

    @Test
    fun closingTheScannerReturnsToExpensesWithNothingSaved() {
        val scanner = start(scanned = null)
        compose.onNodeWithText("No expenses yet").assertExists()
        compose.runOnIdle {
            assertEquals(1, scanner.calls)
            assertEquals(Route.Expenses, navigator.current)
            assertEquals(listOf(DRAFT), expenses.byId.values.toList())
        }
    }

    // Z2 gate: the suggestion shows in the form; the category the user picks instead is the one saved (ADR 0100).
    @Test
    fun theSuggestedCategoryShowsAndTheEditedOneIsSaved() {
        start(suggestion = BAR.id)
        // The lookup waits for a pause in typing (300 ms).
        compose.waitUntil(5_000) {
            compose
                .onAllNodesWithText(
                    "Suggested from your past choices",
                    substring = true,
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        compose.onNodeWithText("Bar").assertIsSelected()
        compose.onNodeWithText("Food").performScrollTo().performClick()
        compose.onNodeWithText("Suggested from your past choices", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.onNodeWithText("No expenses yet").assertExists()
        compose.runOnIdle { assertEquals(FOOD.id, expenses.byId.getValue(DRAFT.id).categoryId) }
    }

    // Z2 gate: a scan survives a 60 s app lock (ADR 0161), and is dropped when the flow is left.
    @Test
    fun aScanSurvivesTheAppLockWithoutScanningAgain() {
        val lock = ToggleLock()
        val scanner = FakeScanner(SCANNED)
        compose.setContent { App(lock, slots = AppSlots(scan = { onClose -> flow(scanner, onClose) })) }
        compose.onNodeWithText("Expenses").performClick()
        compose.onNodeWithContentDescription("Scan receipt").performClick()
        field("Shop").performTextReplacement("Bottega Verdi Milano")
        field("Shop").assert(hasText("Bottega Verdi Milano"))

        lock.state.value = LockState(enabled = true, locked = true)
        compose.onNodeWithText("Tillroll is locked").assertExists()
        compose.mainClock.advanceTimeBy(60_000)
        lock.state.value = LockState(enabled = true, locked = false)

        compose.runOnIdle { assertEquals("the scanner must not open again after unlocking", 1, scanner.calls) }
        field("Shop").assert(hasText("Bottega Verdi Milano"))

        // Back leaves the flow while unlocked: the next scan starts over.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Scan receipt").performClick()
        field("Shop").assert(hasText("BOTTEGA VERDI"))
        compose.runOnIdle { assertEquals(2, scanner.calls) }
    }
}

/** A lock the test opens and closes by setting [state]. */
private class ToggleLock : AppLock by FixedAppLock() {
    override val state = MutableStateFlow(LockState(enabled = true))
}
