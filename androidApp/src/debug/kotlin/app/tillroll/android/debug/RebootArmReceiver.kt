package app.tillroll.android.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.ExistingWorkPolicy
import app.tillroll.android.AppData
import app.tillroll.data.TillrollData
import app.tillroll.reminders.Reminders
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Source
import app.tillroll.shared.domain.toMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

/**
 * Debug builds only: arms the step 2F reboot check (ADR 0130, scripts/reminder-reboot-check.sh). Adds an expense
 * whose return date is tomorrow and queues a reminder check in 90 s. The script then reboots the device.
 *
 * Armed in the real app, not from an instrumented test: the system force-stops a package when its instrumentation
 * ends, and a force-stopped app loses its jobs and gets no boot broadcast. Only the shell can send this broadcast
 * (it holds DUMP). Result code 1 means armed.
 */
class RebootArmReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val opened = AppData.open(context)
                check(opened is TillrollData.Opened.Ready) {
                    "store not readable: ${(opened as? TillrollData.Opened.KeyLost)?.reason ?: (opened as TillrollData.Opened.Unavailable).reason}"
                }
                val zone = TimeZone.currentSystemDefault()
                val now = Clock.System.now().toMillis()
                // The process's shared store: not closed here.
                opened.data.let {
                    it.expenses.upsert(
                        Expense(
                            id = ExpenseId("exp-reboot-check"),
                            amount = Money(4990, Currency.EUR),
                            converted = null,
                            occurrence = Occurrence.of(now, zone),
                            merchant = MERCHANT,
                            categoryId = null,
                            accountId = null,
                            source = Source.MANUAL,
                            sourceRef = null,
                            status = ExpenseStatus.CONFIRMED,
                            note = "",
                            reimbursement = null,
                            // Tomorrow, inside the 3-day lead: still due if the check runs after midnight.
                            returnBy = Clock.System.todayIn(zone).plus(1, DateTimeUnit.DAY),
                            warrantyUntil = null,
                            createdAt = now,
                            updatedAt = now,
                        ),
                    )
                }
                // Forget reminders already sent (the sent set in Reminders), so this one shows again.
                context
                    .getSharedPreferences("reminders", Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .commit()
                Reminders.enqueue(context, ExistingWorkPolicy.REPLACE, 90.seconds).result.get()
                pending.resultCode = 1
            } catch (e: Exception) {
                pending.resultData = e.toString()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** scripts/reminder-reboot-check.sh looks for this name in the notification. */
        const val MERCHANT = "Reboot check shop"
    }
}
