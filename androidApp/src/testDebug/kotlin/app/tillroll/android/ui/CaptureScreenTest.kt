package app.tillroll.android.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Source
import app.tillroll.shared.ui.TillrollApp
import app.tillroll.shared.ui.navigation.Navigator
import app.tillroll.shared.ui.navigation.Route
import app.tillroll.shared.ui.screens.CaptureUi
import app.tillroll.shared.ui.theme.TillrollTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Instant

/** The Google Pay capture screen (step 2A, ADR 0080) with access on and invented drafts; its buttons. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class CaptureScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val stack = listOf(Route.Overview, Route.Settings, Route.NotificationAccess)

    private fun draft(
        id: String,
        merchant: String,
        amount: Money,
        at: String,
    ): Expense {
        val instant = Instant.parse(at)
        return Expense(
            ExpenseId(id),
            amount,
            null,
            Occurrence.of(instant, TimeZone.of("Europe/Rome")),
            merchant,
            null,
            null,
            Source.GOOGLE_PAY,
            "wallet:k$id:${instant.toEpochMilliseconds()}",
            ExpenseStatus.DRAFT,
            "",
            null,
            null,
            null,
            instant,
            instant,
        )
    }

    private val drafts =
        listOf(
            draft("d1", "PIZZERIA CORSO", Money(3350, Currency.EUR), "2026-12-15T19:40:00Z"),
            draft("d2", "Burger Place", Money(1830, Currency.USD), "2026-12-14T12:05:00Z"),
        )

    private fun show(
        state: CaptureUi,
        dark: Boolean = false,
    ) = compose.setContent { TillrollTheme(darkTheme = dark) { TillrollApp(Navigator(stack), capture = state) } }

    @Test
    fun accessOnLight() {
        show(CaptureUi(granted = true, drafts = drafts))
        compose.onRoot().captureRoboImage(screenshot("notification_access_on_light"))
        compose.assertAccessible()
    }

    @Test
    fun accessOnDark() {
        show(CaptureUi(granted = true, drafts = drafts), dark = true)
        compose.onRoot().captureRoboImage(screenshot("notification_access_on_dark"))
        compose.assertAccessible()
    }

    @Test
    fun buttonsOpenTheSystemScreens() {
        var grant = 0
        var appInfo = 0
        show(CaptureUi(onGrant = { grant++ }, onAppInfo = { appInfo++ }))
        compose.onNodeWithText("Turn on notification access").performClick()
        compose.onNodeWithText("Open App info").performScrollTo().performClick()
        assertEquals(1, grant)
        assertEquals(1, appInfo)
    }

    @Test
    fun storeUnavailableIsSaidNotShownAsEmpty() {
        show(CaptureUi(granted = true, storeReady = false))
        compose.onNodeWithText("storage is not available", substring = true).assertExists()
        compose.onNodeWithText("No payments captured yet.").assertDoesNotExist()
    }

    @Test
    fun draftOpensItsDetail() {
        val navigator = Navigator(stack)
        val state = CaptureUi(granted = true, drafts = drafts)
        compose.setContent { TillrollTheme { TillrollApp(navigator, capture = state) } }
        compose.onNodeWithText("Burger Place").performClick()
        assertEquals(Route.ExpenseDetail("d2"), navigator.current)
    }
}
