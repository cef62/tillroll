package app.tillroll.reminders

import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Source
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class ReminderCheckTest {
    private val rome = TimeZone.of("Europe/Rome")

    private class FakeClock(
        var now: Instant,
    ) : Clock {
        override fun now() = now
    }

    private class FakeExpenses(
        var list: List<Expense>,
    ) : ExpenseRepository {
        override suspend fun withReminderFrom(from: LocalDate) =
            list.filter {
                (it.returnBy ?: LocalDate(1900, 1, 1)) >= from ||
                    (it.warrantyUntil ?: LocalDate(1900, 1, 1)) >= from
            }

        override fun observeMonth(month: YearMonth): Flow<List<Expense>> = TODO()

        override fun observeDrafts(): Flow<List<Expense>> = TODO()

        override suspend fun get(id: ExpenseId): Expense? = TODO()

        override suspend fun all(): List<Expense> = TODO()

        override suspend fun findBySourceRef(
            source: Source,
            ref: String,
        ): Expense? = TODO()

        override suspend fun findNear(
            amount: Money,
            at: Instant,
            window: Duration,
        ): List<Expense> = TODO()

        override suspend fun upsert(expense: Expense) = TODO()

        override suspend fun delete(id: ExpenseId) = TODO()
    }

    private val created = Instant.parse("2026-12-01T10:00:00Z")

    private fun expense(
        id: String,
        returnBy: LocalDate? = null,
        warrantyUntil: LocalDate? = null,
        merchant: String = "Shop $id",
    ) = Expense(
        id = ExpenseId(id),
        amount = Money(1999, Currency.EUR),
        converted = null,
        occurrence = Occurrence(LocalDate(2026, 12, 1), null, rome),
        merchant = merchant,
        categoryId = null,
        accountId = null,
        source = Source.MANUAL,
        sourceRef = null,
        status = ExpenseStatus.CONFIRMED,
        note = "",
        reimbursement = null,
        returnBy = returnBy,
        warrantyUntil = warrantyUntil,
        createdAt = created,
        updatedAt = created,
    )

    /** 09:00 in Rome on [date], when the daily check runs. */
    private fun morningOf(date: LocalDate) = date.atStartOfDayIn(rome) + 9.hours

    /** Runs the daily check each day from [from] to [to] and records which titles each day showed. */
    private suspend fun runDays(
        repo: ExpenseRepository,
        from: LocalDate,
        to: LocalDate,
        enabled: (LocalDate) -> Boolean = { true },
    ): Map<LocalDate, List<String>> {
        val clock = FakeClock(morningOf(from))
        var sent = emptySet<String>()
        val shown = mutableMapOf<LocalDate, List<String>>()
        while (true) {
            val today = clock.now.toLocalDateTime(rome).date
            val day = mutableListOf<String>()
            sent =
                checkReminders(repo, clock, rome, sent) { r, t ->
                    enabled(t).also { if (it) day += "${r.expenseId} ${r.title(t)}" }
                }
            if (day.isNotEmpty()) shown[today] = day
            if (today >= to) return shown
            clock.now += 1.days
        }
    }

    @Test
    fun returnReminderShowsOnceThreeDaysBefore() =
        runTest {
            val repo = FakeExpenses(listOf(expense("a", returnBy = LocalDate(2026, 12, 20))))
            val shown = runDays(repo, LocalDate(2026, 12, 10), LocalDate(2026, 12, 25))
            assertEquals(mapOf(LocalDate(2026, 12, 17) to listOf("a Return window closes in 3 days")), shown)
        }

    @Test
    fun warrantyReminderShowsThirtyDaysBefore() =
        runTest {
            val repo = FakeExpenses(listOf(expense("w", warrantyUntil = LocalDate(2027, 1, 31))))
            val shown = runDays(repo, LocalDate(2026, 12, 20), LocalDate(2027, 2, 5))
            assertEquals(mapOf(LocalDate(2027, 1, 1) to listOf("w Warranty ends in 30 days")), shown)
        }

    @Test
    fun bothDatesOfOneExpenseRemindSeparately() =
        runTest {
            val repo = FakeExpenses(listOf(expense("b", LocalDate(2026, 12, 20), LocalDate(2027, 1, 10))))
            val shown = runDays(repo, LocalDate(2026, 12, 1), LocalDate(2027, 1, 20))
            assertEquals(
                mapOf(
                    LocalDate(2026, 12, 11) to listOf("b Warranty ends in 30 days"),
                    LocalDate(2026, 12, 17) to listOf("b Return window closes in 3 days"),
                ),
                shown,
            )
        }

    @Test
    fun missedDaysCatchUpWhileStillDue() =
        runTest {
            // The phone was off from the 16th to the 18th: the first check after that still reminds, once.
            val repo = FakeExpenses(listOf(expense("c", returnBy = LocalDate(2026, 12, 20))))
            val clock = FakeClock(morningOf(LocalDate(2026, 12, 19)))
            val titles = mutableListOf<String>()
            val sent =
                checkReminders(repo, clock, rome, emptySet()) { r, t ->
                    titles += r.title(t)
                    true
                }
            assertEquals(listOf("Return window closes tomorrow"), titles)
            clock.now += 1.days
            assertEquals(sent, checkReminders(repo, clock, rome, sent) { _, _ -> error("shown twice") })
        }

    @Test
    fun aDateThatPassedNeverReminds() =
        runTest {
            val repo = FakeExpenses(listOf(expense("d", returnBy = LocalDate(2026, 12, 20))))
            val shown = runDays(repo, LocalDate(2026, 12, 21), LocalDate(2026, 12, 30))
            assertEquals(emptyMap(), shown)
        }

    @Test
    fun notificationsOffKeepsTheReminderForALaterDay() =
        runTest {
            val repo = FakeExpenses(listOf(expense("e", returnBy = LocalDate(2026, 12, 20))))
            val shown =
                runDays(repo, LocalDate(2026, 12, 10), LocalDate(2026, 12, 25)) { it >= LocalDate(2026, 12, 19) }
            assertEquals(mapOf(LocalDate(2026, 12, 19) to listOf("e Return window closes tomorrow")), shown)
        }

    @Test
    fun changedDateRemindsAgainAndOldKeysArePruned() =
        runTest {
            val repo = FakeExpenses(listOf(expense("f", returnBy = LocalDate(2026, 12, 20))))
            val clock = FakeClock(morningOf(LocalDate(2026, 12, 18)))
            var sent = checkReminders(repo, clock, rome, emptySet()) { _, _ -> true }
            assertEquals(setOf("f:RETURN:2026-12-20"), sent)

            repo.list = listOf(expense("f", returnBy = LocalDate(2026, 12, 21)))
            sent = checkReminders(repo, clock, rome, sent) { _, _ -> true }
            assertEquals(setOf("f:RETURN:2026-12-21"), sent)

            repo.list = emptyList()
            assertEquals(emptySet(), checkReminders(repo, clock, rome, sent) { _, _ -> error("deleted") })
        }

    @Test
    fun todayFollowsThePhoneZoneNotUtc() =
        runTest {
            // 23:30 UTC on the 16th is already the 17th in Rome: three days before the 20th.
            val repo = FakeExpenses(listOf(expense("g", returnBy = LocalDate(2026, 12, 20))))
            val clock = FakeClock(Instant.parse("2026-12-16T23:30:00Z"))
            val titles = mutableListOf<String>()
            checkReminders(repo, clock, rome, emptySet()) { r, t ->
                titles += r.title(t)
                true
            }
            assertEquals(listOf("Return window closes in 3 days"), titles)
        }

    @Test
    fun textNamesMerchantAndDate() {
        val r = Reminder(ExpenseId("x"), "  ", ReminderKind.RETURN, LocalDate(2026, 12, 20))
        assertEquals("An expense: return by 20 Dec 2026", r.text())
        assertEquals(
            "Shop: warranty until 01 Jan 2027",
            r.copy(merchant = "Shop", kind = ReminderKind.WARRANTY, date = LocalDate(2027, 1, 1)).text(),
        )
        assertEquals("Return window closes today", r.title(LocalDate(2026, 12, 20)))
    }

    @Test
    fun nextCheckIsTheNextNineOClockLocal() {
        assertEquals(Instant.parse("2026-12-16T08:00:00Z"), nextCheck(Instant.parse("2026-12-16T07:59:59Z"), rome))
        assertEquals(Instant.parse("2026-12-17T08:00:00Z"), nextCheck(Instant.parse("2026-12-16T08:00:00Z"), rome))
        // Summer time starts on 29 March 2026: 09:00 is then 07:00 UTC.
        assertEquals(Instant.parse("2026-03-29T07:00:00Z"), nextCheck(Instant.parse("2026-03-28T10:00:00Z"), rome))
        val ny = TimeZone.of("America/New_York")
        assertEquals(Instant.parse("2026-12-16T14:00:00Z"), nextCheck(Instant.parse("2026-12-16T08:00:00Z"), ny))
    }
}
