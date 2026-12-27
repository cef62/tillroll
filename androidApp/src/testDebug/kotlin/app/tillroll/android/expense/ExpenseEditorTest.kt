package app.tillroll.android.expense

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import app.tillroll.android.scan.BAR
import app.tillroll.android.scan.DRAFT
import app.tillroll.android.scan.FOOD
import app.tillroll.android.scan.FakeAccounts
import app.tillroll.android.scan.FakeAttachments
import app.tillroll.android.scan.FakeCategories
import app.tillroll.android.scan.FakeExpenses
import app.tillroll.android.scan.NOW
import app.tillroll.android.scan.ROME
import app.tillroll.android.ui.PHONE
import app.tillroll.android.ui.demoPreview
import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Reimbursement
import app.tillroll.shared.domain.ReimbursementStatus
import app.tillroll.shared.domain.Source
import app.tillroll.shared.expense.NewAttachment
import app.tillroll.shared.ui.expense.ExpenseEditor
import app.tillroll.shared.ui.theme.TillrollTheme
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Z2 gate: add, edit and confirm through the shared form, on in-memory repositories. Invented data only. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class ExpenseEditorTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val expenses = FakeExpenses()
    private val attachments = FakeAttachments()
    private val categories = FakeCategories(BAR, FOOD)
    private val accounts = FakeAccounts()
    private var done = 0

    /** First byte of each file asked to be drawn, in order. */
    private val drawn = mutableListOf<Byte>()

    private fun open(
        id: ExpenseId? = null,
        suggestion: CategoryId? = null,
        vararg picked: NewAttachment,
    ) {
        val files = picked.iterator()
        compose.setContent {
            TillrollTheme {
                ExpenseEditor(
                    expenseId = id,
                    expenses = expenses,
                    attachments = attachments,
                    categories = categories,
                    accounts = accounts,
                    suggest = { suggestion },
                    pickProof = { if (files.hasNext()) files.next() else null },
                    previews = { bytes, _, _, _ ->
                        drawn += bytes.first()
                        demoPreview()
                    },
                    onDone = { done++ },
                    now = { NOW },
                    zone = ROME,
                )
            }
        }
    }

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label, substring = true))

    // Not a text field: the converted field's suffix also reads "USD" or "EUR".
    private fun tap(text: String) =
        compose
            .onNode(hasText(text) and hasClickAction() and !hasSetTextAction())
            .performScrollTo()
            .performClick()

    private fun waitFor(text: String) =
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }

    @Test
    fun aNewExpenseSavesEveryFieldWithTheSuggestedCategory() {
        open(
            suggestion = BAR.id,
            picked = arrayOf(NewAttachment(byteArrayOf(1, 2), "image/jpeg", "b".repeat(64), AttachmentKind.RECEIPT)),
        )
        compose.onNodeWithText("Add expense").assertExists()
        field("Amount").performTextReplacement("23.45")
        tap("USD")
        field("Charged to the card").performTextReplacement("21,57")
        field("Date").performTextReplacement("2027-01-05")
        field("Time").performTextReplacement("1230")
        field("Shop").performTextReplacement("Joe's Diner")
        waitFor("Suggested from your past choices")
        tap("Cash")
        tap("Work expense, to be paid back")
        tap("Claimed")
        field("Note").performTextReplacement("team lunch")
        tap("Add receipt")
        waitFor("Receipt · JPEG")
        tap("Save")
        compose.waitUntil(5_000) { done == 1 }

        val saved = expenses.byId.values.single()
        assertEquals(Money(2345, Currency.USD), saved.amount)
        assertEquals(Money(2157, Currency.EUR), saved.converted)
        assertEquals(LocalDate(2027, 1, 5), saved.occurrence.date)
        assertEquals("Joe's Diner", saved.merchant)
        assertEquals(BAR.id, saved.categoryId)
        assertEquals(Reimbursement(ReimbursementStatus.CLAIMED, null), saved.reimbursement)
        assertEquals("team lunch", saved.note)
        assertEquals(Source.MANUAL, saved.source)
        assertEquals(ExpenseStatus.CONFIRMED, saved.status)
        assertEquals(
            AccountKind.CASH,
            accounts.all.value
                .single { it.id == saved.accountId }
                .kind,
        )
        assertEquals(
            saved.id,
            attachments.stored.values
                .single()
                .expenseId,
        )
    }

    @Test
    fun anEditShowsTheSavedValuesAndChangesOnlyWhatWasEdited() {
        val stored = DRAFT.copy(status = ExpenseStatus.CONFIRMED, categoryId = FOOD.id, note = "dinner")
        expenses.byId[stored.id] = stored
        open(stored.id, suggestion = BAR.id)
        compose.onNodeWithText("Edit expense").assertExists()
        field("Amount").assert(hasText("23.45"))
        field("Shop").assert(hasText("SumUp *Bottega Verdi"))
        field("Note").assert(hasText("dinner"))
        field("Note").performTextReplacement("dinner with the team")
        tap("Save")
        compose.waitUntil(5_000) { done == 1 }
        val saved = expenses.byId.getValue(stored.id)
        assertEquals(stored.copy(note = "dinner with the team", updatedAt = NOW), saved)
        assertEquals("a confirmed category is never replaced by a suggestion", FOOD.id, saved.categoryId)
    }

    @Test
    fun savingAGooglePayDraftConfirmsIt() {
        expenses.byId[DRAFT.id] = DRAFT
        open(DRAFT.id)
        compose.onNodeWithText("Confirm expense").assertExists()
        tap("Food")
        tap("Save")
        compose.waitUntil(5_000) { done == 1 }
        val saved = expenses.byId.getValue(DRAFT.id)
        assertEquals(DRAFT.copy(status = ExpenseStatus.CONFIRMED, categoryId = FOOD.id, updatedAt = NOW), saved)
    }

    @Test
    fun anInvalidFormSavesNothingAndShowsWhy() {
        open()
        field("Shop").performTextReplacement("Bar")
        tap("Save")
        compose.onNodeWithText("Enter the amount paid, like 23.45").assertExists()
        compose.runOnIdle {
            assertEquals(0, done)
            assertTrue(expenses.byId.isEmpty())
        }
    }

    // Review round 1 (PR 33): valid as text, but 00:30 on 1 January 1900 in Rome is 1899 in UTC.
    @Test
    fun aDateOutsideTheDomainYearsInTheZoneSaysItCouldNotSave() {
        open()
        field("Amount").performTextReplacement("3")
        field("Shop").performTextReplacement("Bar")
        field("Date").performTextReplacement("1900-01-01")
        field("Time").performTextReplacement("00:30")
        tap("Save")
        compose.onNodeWithText("Could not save", substring = true).performScrollTo().assertExists()
        compose.runOnIdle { assertTrue(expenses.byId.isEmpty()) }
    }

    @Test
    fun aNewCategoryIsCreatedAndSelected() {
        open()
        tap("New category")
        field("Category name").performTextReplacement("Taxi")
        tap("Add")
        compose.onNodeWithText("Taxi").assertIsSelected()
        compose.runOnIdle { assertEquals(1, categories.all.value.count { it.name == "Taxi" }) }
    }

    @Test
    fun removingAFileKeepsTheOthersPreview() {
        open(
            picked =
                arrayOf(
                    NewAttachment(ByteArray(1_000) { 1 }, "image/jpeg", "a".repeat(64), AttachmentKind.RECEIPT),
                    NewAttachment(ByteArray(5_000) { 2 }, "image/jpeg", "b".repeat(64), AttachmentKind.RECEIPT),
                ),
        )
        tap("Add receipt")
        waitFor("1 KB")
        tap("Add receipt")
        waitFor("5 KB")
        compose.onNodeWithContentDescription("Remove Receipt · JPEG · 1 KB").performScrollTo().performClick()
        drawn.clear()
        tap("Receipt · JPEG · 5 KB")
        compose.onNode(isDialog()).assertExists()
        compose.runOnIdle { assertEquals("only the viewer draws, and the file tapped", listOf<Byte>(2), drawn) }
    }

    @Test
    fun theDatePickerFillsTheFieldItWasOpenedFrom() {
        open()
        field("Date").performTextReplacement("2026-03-05")
        compose.onNodeWithContentDescription("Pick a date: Date").performScrollTo().performClick()
        // Opens on the typed date.
        compose.onNode(hasText("March 5, 2026", substring = true) and isSelected()).assertExists()
        compose.onNode(hasText("March 14, 2026", substring = true) and hasClickAction()).performClick()
        compose.onNodeWithText("OK").performClick()
        field("Date").assert(hasText("2026-03-14"))

        // A year the picker does not have must not crash it, and Cancel changes nothing.
        field("Return by").performScrollTo().performTextReplacement("9999-01-01")
        compose.onNodeWithContentDescription("Pick a date: Return by (optional)").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        field("Return by").assert(hasText("9999-01-01"))
    }

    @Test
    fun aMissingExpenseSaysSo() {
        open(ExpenseId("gone"))
        compose.onNodeWithText("This expense no longer exists.").assertExists()
    }
}
