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
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.tillroll.data.TillrollData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import java.util.UUID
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
    private const val MAX_ACTIVE = 40
    private const val PUBLIC_TITLE = "Return or warranty reminder"

    /** Starts the daily check unless it is already queued. Call on every app start: it revives a broken chain. */
    fun start(context: Context) {
        enqueue(context, ExistingWorkPolicy.KEEP, untilNextCheck())
    }

    /**
     * Queues the next check behind the running one [self]. Not REPLACE (it would cancel the running worker) and not
     * KEEP (it keeps the running worker and drops the next): APPEND waits for this run to end, then starts the delay.
     * A re-run of an interrupted check finds its successor already queued: it adds none (every interruption would
     * lengthen the chain for good) and gives it a fresh delay (the old one was counted from the interrupted run).
     * Waits until stored, so the check never runs before tomorrow's run is safe.
     */
    internal suspend fun scheduleNext(
        context: Context,
        self: UUID,
    ) {
        withContext(Dispatchers.IO) {
            val work = WorkManager.getInstance(context)
            val next = work.getWorkInfosForUniqueWork(WORK).get().firstOrNull { it.id != self && !it.state.isFinished }
            if (next == null) {
                enqueue(context, ExistingWorkPolicy.APPEND_OR_REPLACE, untilNextCheck()).result.get()
            } else {
                work.updateWork(request(untilNextCheck(), next.id)).get()
            }
        }
    }

    /** A check after [delay]; the debug reboot check uses it directly. The operation completes once stored. */
    fun enqueue(
        context: Context,
        policy: ExistingWorkPolicy,
        delay: Duration,
    ): Operation = WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, request(delay))

    private fun request(
        delay: Duration,
        id: UUID? = null,
    ) = OneTimeWorkRequestBuilder<ReminderWorker>()
        .setInitialDelay(delay.inWholeMilliseconds.coerceAtLeast(0), TimeUnit.MILLISECONDS)
        .apply { if (id != null) setId(id) }
        .build()

    // ponytail: the delay is fixed when queued, so a change of time zone moves the next check by the zone
    // difference for one day; the check after it is computed in the new zone.
    private fun untilNextCheck(): Duration {
        val now = Clock.System.now()
        return nextCheck(now, TimeZone.currentSystemDefault()) - now
    }

    /** One check now: posts what is due and saves the sent set. */
    internal suspend fun check(context: Context) {
        val opened = TillrollData.open(context)
        if (opened !is TillrollData.Opened.Ready) {
            // Key lost or store unavailable: nothing can be read, tomorrow's run tries again.
            val why =
                when (opened) {
                    is TillrollData.Opened.KeyLost -> "key lost: ${opened.reason}"
                    is TillrollData.Opened.Unavailable -> "unavailable: ${opened.reason}"
                    is TillrollData.Opened.Ready -> "ready"
                }
            Log.w(TAG, "store not readable, $why")
            return
        }
        // ponytail: a second store handle next to the app's own (TillrollData says one per process). It only reads,
        // so the UI's invalidation tracker misses nothing; step 2Z can hand the app's handle in instead.
        opened.data.use { data ->
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val sent = prefs.getStringSet(SENT, emptySet()).orEmpty()
            // Android drops posts silently past about 50 active notifications per app, and the active list lags
            // behind posts made in this run: count once, then count down, and leave the rest unsent for a later day.
            var room = MAX_ACTIVE - NotificationManagerCompat.from(context).activeNotifications.size
            val next =
                checkReminders(data.expenses, Clock.System, TimeZone.currentSystemDefault(), sent) { reminder, today ->
                    room > 0 && show(context, reminder, today).also { if (it) room-- }
                }
            // commit, not apply: the process may end as soon as the worker returns.
            prefs.edit().putStringSet(SENT, next).commit()
            Log.i(TAG, "checked: ${sent.size} sent before, ${next.size} now")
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
        // A blocked channel drops the post silently: treat it as off, so the reminder waits unsent.
        val blocked = manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
        if (!manager.areNotificationsEnabled() || blocked) {
            Log.i(TAG, "notifications off (channel blocked: $blocked), ${reminder.kind} reminder waits")
            return false
        }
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
                // The lock screen shows no merchant or date: a reminder says what was bought where.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(
                    NotificationCompat
                        .Builder(context, CHANNEL)
                        .setSmallIcon(android.R.drawable.ic_popup_reminder)
                        .setContentTitle(PUBLIC_TITLE)
                        .build(),
                ).build()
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
        // Queue first, so a crash in the check still leaves tomorrow's run queued.
        val queued = guard("queueing the next check") { Reminders.scheduleNext(applicationContext, id) }
        guard("reminder check") { Reminders.check(applicationContext) }
        // Never failure: a failed run fails the run queued behind it and ends the daily chain. Retry when tomorrow's
        // run could not be queued; the sent set keeps the repeated check from showing a reminder twice.
        return if (queued) Result.success() else Result.retry()
    }

    private suspend fun guard(
        what: String,
        block: suspend () -> Unit,
    ): Boolean =
        try {
            block()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("TillrollReminders", "$what failed", e)
            false
        }
}
