package app.tillroll.android.scan

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.tillroll.android.ui.PHONE
import app.tillroll.android.ui.assertAccessible
import app.tillroll.android.ui.screenshot
import app.tillroll.scan.ui.ConfirmScanScreen
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.expense.ExpenseForm
import app.tillroll.shared.ui.theme.TillrollTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/** The confirm form, light and dark: linked to a payment, and with fields the parser could not fill. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class ScanScreensTest(
    private val name: String,
    private val linked: Boolean,
    private val dark: Boolean,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun screen() {
        val form =
            if (linked) {
                // A suggested category: the hint under the chips shows.
                ExpenseForm("23.45", Currency.EUR, "2026-12-08", "15:32", "BOTTEGA VERDI", categoryId = BAR.id)
            } else {
                ExpenseForm("", Currency.USD, "2026-12-08", "", "")
            }
        compose.setContent {
            TillrollTheme(darkTheme = dark) {
                ConfirmScanScreen(
                    form = form,
                    onFormChange = {},
                    categories = listOf(BAR, FOOD),
                    onAddCategory = {},
                    payment = DRAFT.takeIf { linked },
                    linked = linked,
                    onLinkedChange = {},
                    saving = false,
                    saveFailed = false,
                    scanFailed = false,
                    onSave = {},
                    onScanAgain = {},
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
            listOf("scan_confirm_linked" to true, "scan_confirm_empty" to false).flatMap { (name, linked) ->
                listOf(arrayOf<Any>("${name}_light", linked, false), arrayOf<Any>("${name}_dark", linked, true))
            }
    }
}
