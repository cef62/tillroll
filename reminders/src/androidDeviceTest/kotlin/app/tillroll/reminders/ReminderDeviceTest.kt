package app.tillroll.reminders

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Clock

private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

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

/** notify() is asynchronous: the system adds the notification a moment later. Polls until [done] or 5 s pass. */
private fun shownTextsWhen(done: (List<String>) -> Boolean): List<String> {
    var texts = shownTexts()
    repeat(50) {
        if (done(texts)) return texts
        Thread.sleep(100)
        texts = shownTexts()
    }
    return texts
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
                shownTextsWhen { it.isNotEmpty() }.count { it.startsWith("Device test shop: return by") },
                shownTexts().toString(),
            )

            context.getSystemService(NotificationManager::class.java).cancelAll()
            assertIs<ListenableWorker.Result.Success>(worker.doWork())
            // Give a wrong second post time to arrive before asserting there is none.
            Thread.sleep(1_000)
            assertEquals(emptyList(), shownTexts(), "a reminder already sent must not show again")

            // Two runs queue exactly one next check, not two. (This worker is outside WorkManager, so its successor is
            // ENQUEUED, not BLOCKED as in production; the refresh path is the same.)
            val queued = WorkManager.getInstance(context).getWorkInfosForUniqueWork(Reminders.WORK).get()
            val pending = queued.filter { !it.state.isFinished }
            assertEquals(1, pending.size, "exactly one next daily check: $queued")
            // Queued for the next 09:00: never more than a day (plus a daylight-saving hour) away.
            assertTrue(pending.single().initialDelayMillis in 1..25 * 3_600_000L, "delay: $pending")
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
