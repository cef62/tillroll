package app.tillroll.reminders

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import app.tillroll.data.TillrollData
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Source
import app.tillroll.shared.domain.toMillis
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

/** Merchant of the expense the reboot check plants; .github/workflows/reminders-device.yml looks for it. */
const val REBOOT_MERCHANT = "Reboot check shop"

/** Empties the store and the sent set, adds one expense whose return date is today, and allows notifications. */
private fun plant(merchant: String): Unit =
    runBlocking {
        context.deleteDatabase(TillrollData.DB_NAME)
        context
            .getSharedPreferences("reminders", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry
                .getInstrumentation()
                .uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val zone = TimeZone.currentSystemDefault()
        val now = Clock.System.now().toMillis()
        val opened = TillrollData.open(context)
        assertIs<TillrollData.Opened.Ready>(opened)
        opened.data.use {
            it.expenses.upsert(
                Expense(
                    id = ExpenseId("exp-reminder"),
                    amount = Money(4990, Currency.EUR),
                    converted = null,
                    occurrence = Occurrence.of(now, zone),
                    merchant = merchant,
                    categoryId = null,
                    accountId = null,
                    source = Source.MANUAL,
                    sourceRef = null,
                    status = ExpenseStatus.CONFIRMED,
                    note = "",
                    reimbursement = null,
                    returnBy = Clock.System.todayIn(zone),
                    warrantyUntil = null,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }
    }

private fun shownTexts(): List<String> =
    context
        .getSystemService(NotificationManager::class.java)
        .activeNotifications
        .map {
            it.notification.extras
                .getString("android.text")
                .orEmpty()
        }

@RunWith(AndroidJUnit4::class)
class ReminderDeviceTest {
    @After
    fun tearDown() {
        WorkManager
            .getInstance(context)
            .cancelUniqueWork(Reminders.WORK)
            .result
            .get()
        context.getSystemService(NotificationManager::class.java).cancelAll()
    }

    @Test
    fun workerShowsADueReminderOnceAndQueuesTheNextCheck(): Unit =
        runBlocking {
            plant("Device test shop")
            val worker = TestListenableWorkerBuilder<ReminderWorker>(context).build()

            assertIs<ListenableWorker.Result.Success>(worker.doWork())
            assertEquals(
                1,
                shownTexts().count { it.startsWith("Device test shop: return by") },
                shownTexts().toString(),
            )

            context.getSystemService(NotificationManager::class.java).cancelAll()
            assertIs<ListenableWorker.Result.Success>(worker.doWork())
            assertEquals(emptyList(), shownTexts(), "a reminder already sent must not show again")

            // Two runs (a re-run after an interruption looks the same) queue exactly one next check, not a chain.
            val queued = WorkManager.getInstance(context).getWorkInfosForUniqueWork(Reminders.WORK).get()
            assertEquals(1, queued.count { !it.state.isFinished }, "exactly one next daily check: $queued")
        }

    @Test
    fun workerSurvivesAMissingStore(): Unit =
        runBlocking {
            // No key and no database: open creates them, finds no expense, and the worker still succeeds.
            context.deleteDatabase(TillrollData.DB_NAME)
            val worker = TestListenableWorkerBuilder<ReminderWorker>(context).build()
            assertIs<ListenableWorker.Result.Success>(worker.doWork())
            assertEquals(emptyList(), shownTexts())
        }
}

/** No teardown here: the queued check must outlive this test. */
@RunWith(AndroidJUnit4::class)
class RebootArm {
    /**
     * Arms the reboot check (gate: "reminder fires after reboot"). Runs only when the workflow passes
     * `-e reboot arm`; it queues a check in 90 s, then the workflow reboots the emulator and waits for the
     * notification. Notifications do not survive a reboot, so one seen afterwards was posted after it.
     */
    @Test
    fun armRebootCheck() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("reboot") == "arm")
        plant(REBOOT_MERCHANT)
        // Wait until WorkManager stored it: the workflow reboots right after this test.
        Reminders.enqueue(context, ExistingWorkPolicy.REPLACE, 90.seconds).result.get()
    }
}
