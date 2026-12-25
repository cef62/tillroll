package app.tillroll.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.tillroll.android.capture.Capture
import app.tillroll.android.capture.NotificationAccess
import app.tillroll.android.capture.WalletListenerService
import app.tillroll.backup.BackupFolder
import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetId
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.newId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Step 2Z gate (ADR 0150), in the real app on the real store: a captured Google Pay draft shows in Expenses, is
 * confirmed there with a category, counts in the dashboard and raises the 80 % alert notification; then export, erase
 * and restore from Settings give zero differences.
 */
@RunWith(AndroidJUnit4::class)
class AppGateDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val notifications = context.getSystemService(NotificationManager::class.java)

    // Unique per run: the emulator's database outlives a run.
    private val run = Random.nextInt(100_000, 999_999)
    private val merchant = "GATE SHOP $run"
    private val category = Category(CategoryId(newId()), "Gate $run", null, archived = false)
    private val budget = Budget(BudgetId(newId()), category.id, Money(4000, Currency.EUR))

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use {
            String(it.readBytes())
        }

    private fun store(): Store =
        runBlocking {
            val opened = AppData.open(context)
            assertTrue(opened is StoreState.Ready, "store does not open: $opened")
            opened.store
        }

    // Granted before the activity starts, so it shows no permission dialog over the screen under test.
    @get:Rule(order = 0)
    val grants =
        object : org.junit.rules.ExternalResource() {
            override fun before() {
                shell("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
                val listener = ComponentName(context, WalletListenerService::class.java).flattenToString()
                shell("cmd notification allow_listener $listener")
                runBlocking { withTimeout(TIMEOUT) { while (!NotificationAccess.isGranted(context)) delay(100) } }
            }
        }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun seed() {
        notifications.createNotificationChannel(
            NotificationChannel(Capture.TEST_CHANNEL, "Capture test", NotificationManager.IMPORTANCE_DEFAULT),
        )
        runBlocking {
            store().categories.upsert(category)
            store().budgets.upsert(budget)
        }
    }

    @After
    fun cleanUp() {
        Backups.testFolder = null
        notifications.cancelAll()
    }

    private fun waitForText(
        text: String,
        substring: Boolean = false,
    ) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun clickable(text: String) =
        compose.onNode(
            hasText(text) and hasClickAction() and !hasAnyAncestor(isDialog()),
        )

    @Test
    fun draftConfirmedCountsAndAlertsThenExportEraseRestoreHasZeroDifferences() {
        // A Wallet payment of €33.50 against a €40 limit: 83 %.
        notifications.notify(
            run,
            Notification
                .Builder(context, Capture.TEST_CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_more)
                .setContentTitle(merchant)
                .setContentText("€33.50 with credito blu")
                .build(),
        )
        val draft =
            runBlocking {
                withTimeout(TIMEOUT) {
                    store().expenses.observeDrafts().first { list -> list.any { it.merchant == merchant } }
                }.single { it.merchant == merchant }
            }

        clickable("Expenses").performClick()
        waitForText(merchant)
        compose.onNodeWithText(merchant).performClick()
        waitForText("Confirm")
        compose.onNodeWithText(category.name).performScrollTo().performClick()
        compose.onNodeWithText("Confirm").performScrollTo().performClick()

        val confirmed =
            runBlocking {
                withTimeout(TIMEOUT) {
                    while (store().expenses.get(draft.id)?.status != ExpenseStatus.CONFIRMED) delay(100)
                }
                store().expenses.get(draft.id)!!
            }
        assertEquals(category.id, confirmed.categoryId)
        assertEquals(Money(3350, Currency.EUR), confirmed.amount)
        compose.waitUntil(TIMEOUT) {
            notifications.activeNotifications.any { it.tag == BudgetAlerts.NOTIFICATION_TAG + budget.id.value }
        }

        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        clickable("Overview").performClick()
        waitForText("Gate $run: 83% of the €40.00 limit used")

        // Export, erase and restore through the Settings screen, into a folder in memory.
        val folder = MemoryFolder()
        Backups.testFolder = "Gate folder" to folder
        val before = runBlocking { snapshot(store()) }
        clickable("Settings").performClick()
        clickable("Backup").performScrollTo().performClick()
        waitForText("Gate folder")
        clickable("Export now").performClick()
        waitForText("Exported", substring = true)
        clickable("Erase and restore").performClick()
        compose.onNode(hasText("Erase and restore") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitForText("Restored", substring = true)

        val after = runBlocking { snapshot(store()) }
        assertEquals(before, after)
        assertTrue(after.expenses.contains(confirmed), "the confirmed expense is restored")
    }

    private data class Snapshot(
        val expenses: List<Expense>,
        val categories: List<Category>,
        val budgets: List<Budget>,
        val accounts: List<Any>,
        val attachments: List<Pair<Any, String>>,
    )

    private suspend fun snapshot(store: Store): Snapshot {
        val expenses =
            store.data.expenses
                .all()
                .sortedBy { it.id.value }
        return Snapshot(
            expenses,
            store.categories
                .observeAll()
                .first()
                .sortedBy { it.id.value },
            store.budgets
                .observeAll()
                .first()
                .sortedBy { it.id.value },
            store.accounts
                .observeAll()
                .first()
                .sortedBy { it.id.value },
            expenses.flatMap { e ->
                store.attachments.list(e.id).map { a -> a to sha256(checkNotNull(store.attachments.read(a.id))) }
            },
        )
    }

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02x".format(it)
        }

    /** The export layout in memory: root files and `YYYY/MM` files only, as [BackupFolder] asks. */
    private class MemoryFolder : BackupFolder {
        private val files = sortedMapOf<String, ByteArray>()

        override fun list(): Map<String, Long?> =
            synchronized(files) {
                files
                    .filterKeys { path ->
                        val parts = path.split('/')
                        parts.size == 1 || (parts.size == 3 && parts[0].length == 4 && parts[1].length == 2)
                    }.mapValues { it.value.size.toLong() }
            }

        override fun read(path: String) = synchronized(files) { files[path]?.copyOf() }

        override fun write(
            path: String,
            bytes: ByteArray,
        ) {
            synchronized(files) { files[path] = bytes.copyOf() }
        }

        override fun delete(path: String) {
            synchronized(files) { files.remove(path) }
        }
    }

    private companion object {
        const val TIMEOUT = 30_000L
    }
}
