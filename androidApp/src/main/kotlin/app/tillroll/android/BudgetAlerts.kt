package app.tillroll.android

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.tillroll.shared.domain.CategoryRepository
import app.tillroll.spending.BudgetStatus
import app.tillroll.spending.ui.alertMessage
import kotlinx.coroutines.flow.first

/**
 * The system notification for a budget that reached 80 % or 100 % with a save (ADR 0101, 0150). One notification per
 * budget: a later level replaces the earlier one. Notifications off: the dashboard still shows the alert.
 */
class BudgetAlerts(
    context: Context,
) {
    private val app = context.applicationContext

    suspend fun show(
        raised: List<BudgetStatus>,
        categories: CategoryRepository,
    ) {
        val manager = NotificationManagerCompat.from(app)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Budget alerts", NotificationManager.IMPORTANCE_DEFAULT),
        )
        if (!manager.areNotificationsEnabled()) return
        val all = categories.observeAll().first()
        val open =
            app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
                PendingIntent.getActivity(app, 0, it, PendingIntent.FLAG_IMMUTABLE)
            }
        raised.forEach { status ->
            val notification =
                NotificationCompat
                    .Builder(app, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_notify_error)
                    .setContentTitle(TITLE)
                    .setContentText(alertMessage(status, all))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    // The lock screen shows no amounts: they say how much was spent on what.
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(
                        NotificationCompat
                            .Builder(app, CHANNEL)
                            .setSmallIcon(android.R.drawable.stat_notify_error)
                            .setContentTitle(TITLE)
                            .build(),
                    ).build()
            try {
                manager.notify(NOTIFICATION_TAG + status.budget.id.value, 0, notification)
            } catch (e: SecurityException) {
                // POST_NOTIFICATIONS revoked between the check above and this call.
                Log.w("Tillroll", "budget alert refused", e)
            }
        }
    }

    /** Takes back the notifications of budgets whose level fell (a delete, a rolled-back scan): the dashboard shows the rest. */
    fun withdraw(lowered: List<BudgetStatus>) {
        val manager = NotificationManagerCompat.from(app)
        lowered.forEach { manager.cancel(NOTIFICATION_TAG + it.budget.id.value, 0) }
    }

    companion object {
        const val CHANNEL = "tillroll.budget-alerts"
        const val NOTIFICATION_TAG = "tillroll.budget:"
        private const val TITLE = "Spending limit"
    }
}
