package app.tillroll.reminders

import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.format
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.format.char
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.Instant

// Step 2F (ADR 0130): pure reminder logic. The Android side (worker, notifications) is a thin shell around it.

enum class ReminderKind(
    /** How long before the date the reminder is due. */
    val lead: DatePeriod,
) {
    RETURN(DatePeriod(days = 3)),
    WARRANTY(DatePeriod(days = 30)),
}

/** One return-by or warranty date of one expense. */
data class Reminder(
    val expenseId: ExpenseId,
    val merchant: String,
    val kind: ReminderKind,
    val date: LocalDate,
) {
    /** Names this reminder in the sent set. Holds the date, so a changed date reminds again. */
    val key: String get() = "$expenseId:$kind:$date"

    fun isDue(today: LocalDate) = today in date.minus(kind.lead)..date

    fun title(today: LocalDate): String {
        val days = today.daysUntil(date)
        val whenText =
            when (days) {
                0 -> "today"
                1 -> "tomorrow"
                else -> "in $days days"
            }
        return when (kind) {
            ReminderKind.RETURN -> "Return window closes $whenText"
            ReminderKind.WARRANTY -> "Warranty ends $whenText"
        }
    }

    fun text(): String {
        val who = merchant.trim().ifEmpty { "An expense" }
        val day = date.format(DAY)
        return when (kind) {
            ReminderKind.RETURN -> "$who: return by $day"
            ReminderKind.WARRANTY -> "$who: warranty until $day"
        }
    }
}

private val DAY =
    LocalDate.Format {
        day()
        char(' ')
        monthName(MonthNames.ENGLISH_ABBREVIATED)
        char(' ')
        year()
    }

/** Every reminder of [expenses] whose date is today or later. */
fun remindersOf(
    expenses: List<Expense>,
    today: LocalDate,
): List<Reminder> =
    expenses.flatMap { e ->
        listOfNotNull(
            e.returnBy?.let { Reminder(e.id, e.merchant, ReminderKind.RETURN, it) },
            e.warrantyUntil?.let { Reminder(e.id, e.merchant, ReminderKind.WARRANTY, it) },
        ).filter { it.date >= today }
    }

/**
 * One daily check: shows each due reminder not in [sent] and returns the new sent set. A reminder that [show]
 * could not post (notifications off) stays unsent, so it shows on a later day while still due. Keys of dates that
 * passed or changed drop out of the set, so it never grows.
 */
suspend fun checkReminders(
    expenses: ExpenseRepository,
    clock: Clock,
    zone: TimeZone,
    sent: Set<String>,
    show: (Reminder, LocalDate) -> Boolean,
): Set<String> {
    val today = clock.todayIn(zone)
    val all = remindersOf(expenses.withReminderFrom(today), today)
    val shown = all.filter { it.key !in sent && it.isDue(today) && show(it, today) }
    return sent.intersect(all.map { it.key }.toSet()) + shown.map { it.key }
}

/** The daily check runs at this local time, so reminders do not arrive at night. */
val CHECK_TIME = LocalTime(9, 0)

/** The first [CHECK_TIME] in [zone] strictly after [now]. A time in a daylight-saving gap moves forward. */
fun nextCheck(
    now: Instant,
    zone: TimeZone,
): Instant {
    val today = now.toLocalDateTime(zone).date
    val atToday = today.atTime(CHECK_TIME).toInstant(zone)
    return if (atToday > now) atToday else today.plus(DatePeriod(days = 1)).atTime(CHECK_TIME).toInstant(zone)
}
