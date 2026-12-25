package app.tillroll.android.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.tillroll.shared.ui.theme.TillrollTheme
import app.tillroll.tripexport.ui.ExportDone
import app.tillroll.tripexport.ui.RateField
import app.tillroll.tripexport.ui.TripExportScreen
import app.tillroll.tripexport.ui.TripExportUi
import app.tillroll.tripexport.ui.TripStrings
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Trip export screen (ADR 0170) with invented data: screenshots light and dark, accessibility, and its buttons. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class TripExportScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val state =
        TripExportUi(
            from = "2026-03-02",
            to = "2026-03-09",
            templates = listOf("Expense claim (USD and EUR)", "Another employer"),
            selected = 0,
            rates =
                listOf(
                    RateField(TripStrings.rateLabel("EUR", "USD"), "1.0423", "ECB rate of 2026-12-18"),
                    RateField(TripStrings.rateLabel("USD", "EUR"), "0.959417", "ECB rate of 2026-12-18"),
                ),
            summary = TripStrings.summary(expenses = 14, receipts = 11, drafts = 2),
            done =
                ExportDone(
                    csvName = "trip_2026-03-02_2026-03-09.csv",
                    rows = 14,
                    zipName = "receipts_2026-03-02_2026-03-09.zip",
                    receipts = 11,
                    zipBytes = 3_412_345,
                    unreadable = 0,
                ),
        )

    private fun show(
        dark: Boolean,
        onExport: () -> Unit = {},
        onShare: () -> Unit = {},
        onTemplate: (Int) -> Unit = {},
    ) = compose.setContent {
        TillrollTheme(darkTheme = dark) {
            TripExportScreen(state, {}, {}, onTemplate, {}, { _, _ -> }, {}, onExport, onShare, {})
        }
    }

    @Test
    fun light() {
        show(dark = false)
        compose.onRoot().captureRoboImage(screenshot("trip_export_ready_light"))
        compose.assertAccessible()
    }

    @Test
    fun dark() {
        show(dark = true)
        compose.onRoot().captureRoboImage(screenshot("trip_export_ready_dark"))
        compose.assertAccessible()
    }

    @Test
    fun buttonsReachTheRoute() {
        var exports = 0
        var shares = 0
        var template = -1
        show(dark = false, onExport = { exports++ }, onShare = { shares++ }, onTemplate = { template = it })
        compose.onNodeWithText("Another employer").performScrollTo().performClick()
        compose.onNodeWithText(TripStrings.EXPORT).performScrollTo().performClick()
        compose.onNodeWithText(TripStrings.SHARE).performScrollTo().performClick()
        assertEquals(Triple(1, 1, 1), Triple(template, exports, shares))
        compose.onNodeWithText("receipts_2026-03-02_2026-03-09.zip: 11 files, 3.4 MB").assertExists()
        compose
            .onNodeWithText(
                "14 work expenses, 11 receipts. 2 drafts not included: confirm them first.",
            ).assertExists()
    }
}
