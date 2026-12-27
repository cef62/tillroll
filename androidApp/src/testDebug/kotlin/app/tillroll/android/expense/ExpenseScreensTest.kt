package app.tillroll.android.expense

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.tillroll.android.scan.BAR
import app.tillroll.android.scan.FOOD
import app.tillroll.android.ui.PHONE
import app.tillroll.android.ui.assertAccessible
import app.tillroll.android.ui.demoPreview
import app.tillroll.android.ui.screenshot
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.ReimbursementStatus
import app.tillroll.shared.expense.ExpenseForm
import app.tillroll.shared.ui.expense.ExpenseFormScreen
import app.tillroll.shared.ui.expense.ProofItem
import app.tillroll.shared.ui.theme.TillrollTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.datetime.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/** The shared expense form, light and dark: a new empty expense, and a work expense with a suggestion and proofs. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class ExpenseScreensTest(
    private val name: String,
    private val filled: Boolean,
    private val dark: Boolean,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun screen() {
        val form =
            if (filled) {
                ExpenseForm(
                    amount = "1741.47",
                    currency = Currency.USD,
                    date = "2027-01-05",
                    time = "",
                    merchant = "Hotel on the Strip",
                    converted = "1656.83",
                    categoryId = BAR.id,
                    work = true,
                    reimbursementStatus = ReimbursementStatus.TO_CLAIM,
                )
            } else {
                ExpenseForm.new(LocalDate(2027, 1, 5))
            }
        val proofs =
            if (filled) {
                listOf(
                    ProofItem("a1", AttachmentKind.RECEIPT, "image/jpeg", 240_000, "a"),
                    ProofItem("new:0", AttachmentKind.INVOICE, "application/pdf", 1_200_000, "b"),
                )
            } else {
                emptyList()
            }
        compose.setContent {
            TillrollTheme(darkTheme = dark) {
                ExpenseFormScreen(
                    title = if (filled) "Edit expense" else "Add expense",
                    form = form,
                    onFormChange = {},
                    categories = listOf(BAR, FOOD),
                    onAddCategory = {},
                    proofs = proofs,
                    onAddProof = {},
                    onRemoveProof = {},
                    // The photo shows; the PDF keeps the placeholder a file that cannot be drawn has.
                    preview = { proof, _, _ -> demoPreview().takeIf { proof.mimeType == "image/jpeg" } },
                    saving = false,
                    saveFailed = false,
                    pickFailed = false,
                    onSave = {},
                    onBack = {},
                )
            }
        }
        compose.onRoot().captureRoboImage(screenshot(name))
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun parameters(): List<Array<Any>> =
            listOf("expense_form_new" to false, "expense_form_work" to true).flatMap { (name, filled) ->
                listOf(arrayOf<Any>("${name}_light", filled, false), arrayOf<Any>("${name}_dark", filled, true))
            }
    }
}
