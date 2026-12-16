package app.tillroll.android.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.tillroll.android.AppData
import app.tillroll.data.TillrollData
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Source
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Step 2A gate: posts fake Wallet notifications through the real system and sees drafts appear (ADR 0080). The debug
 * app posts them itself on [Capture.TEST_CHANNEL], which debug builds read like Google Wallet; the listener gets them
 * from the system after a shell grant of Notification access, as a user's grant would give.
 */
@RunWith(AndroidJUnit4::class)
class WalletCaptureDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val listener = ComponentName(context, WalletListenerService::class.java).flattenToString()

    // Unique per run: the emulator's database outlives a run.
    private val run = Random.nextInt(100_000, 999_999)

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use {
            String(it.readBytes())
        }

    @Before
    fun grantAccess() {
        shell("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        notifications.createNotificationChannel(
            NotificationChannel(Capture.TEST_CHANNEL, "Capture test", NotificationManager.IMPORTANCE_DEFAULT),
        )
        shell("cmd notification allow_listener $listener")
        runBlocking { withTimeout(TIMEOUT) { while (!NotificationAccess.isGranted(context)) delay(100) } }
    }

    @After
    fun cleanUp() {
        notifications.cancelAll()
    }

    private fun post(
        id: Int,
        title: String,
        text: String,
    ) = notifications.notify(
        id,
        Notification
            .Builder(context, Capture.TEST_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle(title)
            .setContentText(text)
            .build(),
    )

    private suspend fun expenses(): ExpenseRepository {
        val opened = AppData.open(context)
        assertTrue(opened is TillrollData.Opened.Ready, "store does not open: $opened")
        return opened.data.expenses
    }

    private suspend fun draftOf(merchant: String): Expense =
        withTimeout(TIMEOUT) { expenses().observeDrafts().first { list -> list.any { it.merchant == merchant } } }
            .single { it.merchant == merchant }

    @Test
    fun walletPaymentNotificationBecomesADraft() =
        runBlocking {
            val merchant = "PIZZERIA CORSO $run"
            post(run, merchant, "€33.50 with credito blu")
            val draft = draftOf(merchant)
            assertEquals(Money(3350, Currency.EUR), draft.amount)
            assertEquals(Source.GOOGLE_PAY, draft.source)
            assertEquals(ExpenseStatus.DRAFT, draft.status)
            assertTrue(draft.sourceRef!!.startsWith("wallet:"), draft.sourceRef)
        }

    @Test
    fun usdAndItalianShapesBecomeDrafts() =
        runBlocking {
            post(run, "Burger Place $run", "US$18.30 with my debit")
            post(run + 1, "Bar Centrale $run", "4,50\u00A0€ con Visa •••• 1234")
            assertEquals(Money(1830, Currency.USD), draftOf("Burger Place $run").amount)
            assertEquals(Money(450, Currency.EUR), draftOf("Bar Centrale $run").amount)
        }

    @Test
    fun nonPaymentMakesNoDraftAndIsLogged() =
        runBlocking {
            val title = "Preparing your receipt $run"
            post(run, title, "We're adding the location to your receipt")
            withTimeout(TIMEOUT) {
                while (CaptureLog
                        .file(context)
                        .takeIf { it.exists() }
                        ?.readText()
                        ?.contains(title) != true
                ) {
                    delay(100)
                }
            }
            // A payment posted after it is drafted; by then the non-payment was handled too, and made no draft.
            post(run + 1, "Marker $run", "€1.00 with my debit")
            draftOf("Marker $run")
            assertTrue(expenses().all().none { it.merchant == title })
        }

    @Test
    fun reconnectReplaysActiveNotificationsWithoutDuplicates() =
        runBlocking {
            val merchant = "RAIL - TICKETS $run"
            post(run, merchant, "€134.80 with credito blu")
            draftOf(merchant)
            // The system unbinds and rebinds the listener (as after an update); the notification is still active.
            val connects = connectCount()
            shell("cmd notification disallow_listener $listener")
            shell("cmd notification allow_listener $listener")
            withTimeout(TIMEOUT) { while (connectCount() == connects) delay(100) }
            post(run + 1, "Marker $run", "€1.00 with my debit")
            draftOf("Marker $run")
            delay(2_000)
            assertEquals(1, expenses().all().count { it.merchant == merchant })
        }

    private fun connectCount() =
        CaptureLog
            .file(context)
            .takeIf { it.exists() }
            ?.readLines()
            ?.count { "\"event\":\"connected\"" in it } ?: 0

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
