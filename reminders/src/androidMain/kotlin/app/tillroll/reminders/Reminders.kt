package app.tillroll.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.tillroll.data.TillrollData
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration

/**
 * Return and warranty reminders (ADR 0130): one WorkManager job a day at [CHECK_TIME] reads the store and posts a
 * notification per due reminder. WorkManager keeps the job in its own database and reschedules it after a reboot
 * or an app update.
 */
object Reminders {
    const val WORK = "tillroll-reminders"
    const val CHANNEL = "reminders"
    private const val PREFS = "reminders"
    private const val SENT = "sent"
    private const val TAG = "TillrollReminders"

    /** Starts the daily check unless it is already queued. Call on every app start: it revives a broken chain. */
    fun start(context: Context) = enqueue(context, ExistingWorkPolicy.KEEP, untilNextCheck())

    /**
     * Queues the next check behind the running one. Not REPLACE (it would cancel the running worker) and not KEEP
     * (it keeps the running worker and drops the next): APPEND waits for this run to end, then starts the delay.
     */
    internal fun scheduleNext(context: Context) =
        enqueue(context, ExistingWorkPolicy.APPEND_OR_REPLACE, untilNextCheck())

    /** For the reboot device test: a check after [delay]. */
    fun enqueue(
        context: Context,
        policy: ExistingWorkPolicy,
        delay: Duration,
    ) {
        val request =
            OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(delay.inWholeMilliseconds.coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, request)
    }

    // ponytail: the delay is fixed when queued, so a change of time zone moves the next check by the zone
    // difference for one day; the check after it is computed in the new zone.
    private fun untilNextCheck(): Duration {
        val now = Clock.System.now()
        return nextCheck(now, TimeZone.currentSystemDefault()) - now
    }

    /** One check now. Never throws: a failed run would fail the queued next run too. */
    internal suspend fun check(context: Context) {
        val opened = TillrollData.open(context)
        if (opened !is TillrollData.Opened.Ready) {
            // Key lost or store unavailable: nothing can be read, tomorrow's run tries again.
            Log.w(TAG, "store not readable: $opened")
            return
        }
        // ponytail: a second store handle next to the app's own (TillrollData says one per process). It only reads,
        // so the UI's invalidation tracker misses nothing; step 2Z can hand the app's handle in instead.
        opened.data.use { data ->
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val sent = prefs.getStringSet(SENT, emptySet()).orEmpty()
            val next =
                checkReminders(data.expenses, Clock.System, TimeZone.currentSystemDefault(), sent) { reminder, today ->
                    show(context, reminder, today)
                }
            // commit, not apply: the process may end as soon as the worker returns.
            prefs.edit().putStringSet(SENT, next).commit()
        }
    }

    /** Posts [reminder]; false when the user turned notifications off, so it stays unsent. */
    private fun show(
        context: Context,
        reminder: Reminder,
        today: LocalDate,
    ): Boolean {
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Return and warranty reminders", NotificationManager.IMPORTANCE_DEFAULT),
        )
        if (!manager.areNotificationsEnabled()) return false
        val open =
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE)
            }
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(reminder.title(today))
                .setContentText(reminder.text())
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        return try {
            manager.notify(reminder.key, 0, notification)
            true
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS revoked between the check above and this call.
            Log.w(TAG, "notification refused", e)
            false
        }
    }
}

class ReminderWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // First, so a crash below still leaves tomorrow's run queued.
        Reminders.scheduleNext(applicationContext)
        try {
            Reminders.check(applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("TillrollReminders", "reminder check failed", e)
        }
        return Result.success()
    }
}
