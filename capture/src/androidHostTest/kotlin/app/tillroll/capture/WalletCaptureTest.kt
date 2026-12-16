package app.tillroll.capture

import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountId
import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Source
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

class WalletCaptureTest {
    private val wallet = "com.google.android.apps.walletnfcrel"

    // 2026-12-31 22:30 in Rome is still 31 December there, already 1 January in UTC+2 and later.
    private val postTime = Instant.parse("2026-12-31T21:30:00.123Z").toEpochMilliseconds()

    private fun notification(
        title: String? = "PIZZERIA CORSO",
        text: String? = "€33.50 with credito blu",
        pkg: String = wallet,
        channel: String? = "tapandpay.transactions.low",
        key: String = "0|$wallet|1001|null|10123",
    ) = WalletNotification(pkg, key, postTime, channel, title, text)

    private val expenses = FakeExpenses()
    private val accounts = FakeAccounts()
    private val clock =
        object : Clock {
            override fun now() = Instant.parse("2026-12-31T21:30:01.456789Z")
        }

    private fun capture(testSource: Pair<String, String>? = null) =
        WalletCapture(bundledRules, expenses, accounts, testSource, { TimeZone.of("Europe/Rome") }, clock)

    @Test
    fun makesADraftWithTheAccountOfTheCardNickname() =
        runBlocking<Unit> {
            val card =
                Account(AccountId("a1"), "Blue credit card", AccountKind.CARD, Currency.EUR, "credito blu", false)
            accounts.list += card
            val created = assertIs<WalletCapture.Outcome.Created>(capture().capture(notification())).expense
            assertEquals(Money(3350, Currency.EUR), created.amount)
            assertEquals("PIZZERIA CORSO", created.merchant)
            assertEquals(card.id, created.accountId)
            assertEquals(Source.GOOGLE_PAY, created.source)
            assertEquals(ExpenseStatus.DRAFT, created.status)
            assertEquals("wallet:0|$wallet|1001|null|10123:$postTime", created.sourceRef)
            assertEquals(LocalDate(2026, 12, 31), created.occurrence.date)
            assertEquals(Instant.fromEpochMilliseconds(postTime), created.occurrence.at)
            // Clock readings are cut to milliseconds, as the store keeps them.
            assertEquals(Instant.parse("2026-12-31T21:30:01.456Z"), created.createdAt)
            assertEquals(listOf(created), expenses.all())
        }

    @Test
    fun retryKeepsTheZoneOfTheNotification() =
        runBlocking<Unit> {
            // 23:30 on 31 December in New York, retried after the phone moved to Rome (already 1 January there).
            val ny =
                notification().copy(
                    postTime = Instant.parse("2027-01-01T04:30:00Z").toEpochMilliseconds(),
                    zone = "America/New_York",
                )
            val created = assertIs<WalletCapture.Outcome.Created>(capture().capture(ny)).expense
            assertEquals(LocalDate(2026, 12, 31), created.occurrence.date)
            assertEquals(TimeZone.of("America/New_York"), created.occurrence.zone)
        }

    @Test
    fun unknownCardLeavesTheAccountEmpty() =
        runBlocking<Unit> {
            val created = assertIs<WalletCapture.Outcome.Created>(capture().capture(notification())).expense
            assertEquals(null, created.accountId)
        }

    @Test
    fun sameNotificationTwiceMakesOneDraft() =
        runBlocking<Unit> {
            val c = capture()
            // The listener's replay of active notifications on reconnect races a post of the same notification.
            val outcomes = (1..20).map { async { c.capture(notification()) } }.awaitAll()
            assertEquals(1, outcomes.count { it is WalletCapture.Outcome.Created })
            assertEquals(1, expenses.all().size)
            // A new payment from the same notification slot has a new post time.
            assertIs<WalletCapture.Outcome.Created>(c.capture(notification().copy(postTime = postTime + 60_000)))
            assertEquals(2, expenses.all().size)
        }

    @Test
    fun ignoresOtherAppsAndSilentChannels() =
        runBlocking<Unit> {
            assertEquals(WalletCapture.Outcome.Ignored, capture().capture(notification(pkg = "com.example.chat")))
            assertEquals(
                WalletCapture.Outcome.Ignored,
                capture().capture(notification(channel = "wallet.silent_notifications")),
            )
            assertEquals(emptyList(), expenses.all())
        }

    @Test
    fun testSourceIsCapturedOnlyOnItsChannel() =
        runBlocking<Unit> {
            val c = capture("app.tillroll.debug" to "test")
            assertIs<WalletCapture.Outcome.Created>(
                c.capture(notification(pkg = "app.tillroll.debug", channel = "test")),
            )
            // The app's own reminders and alerts are never payments.
            val alert = notification(pkg = "app.tillroll.debug", channel = "budgets", key = "k2")
            assertEquals(WalletCapture.Outcome.Ignored, c.capture(alert))
            assertEquals(1, expenses.all().size)
        }

    @Test
    fun unreadableWalletNotificationIsReported() =
        runBlocking<Unit> {
            val outcome = capture().capture(notification(title = "Google Wallet", text = "Card added to Wallet"))
            assertEquals(WalletCapture.Outcome.Unparsed, outcome)
            assertEquals(emptyList(), expenses.all())
        }
}

/** Keeps expenses in memory; refuses a second expense with the same source and sourceRef, as the store does. */
class FakeExpenses : ExpenseRepository {
    private val map = MutableStateFlow(mapOf<ExpenseId, Expense>())

    override fun observeMonth(month: YearMonth): Flow<List<Expense>> = TODO()

    override fun observeDrafts(): Flow<List<Expense>> = TODO()

    override suspend fun get(id: ExpenseId) = map.value[id]

    override suspend fun all() = map.value.values.toList()

    override suspend fun withReminderFrom(from: LocalDate): List<Expense> = TODO()

    override suspend fun findBySourceRef(
        source: Source,
        ref: String,
    ): Expense? {
        // Lets other coroutines run between the check and the insert, so a missing lock shows as a duplicate.
        yield()
        return map.value.values.firstOrNull { it.source == source && it.sourceRef == ref }
    }

    override suspend fun findNear(
        amount: Money,
        at: Instant,
        window: Duration,
    ): List<Expense> = TODO()

    override suspend fun upsert(expense: Expense) {
        yield()
        val clash = map.value.values.any { it.id != expense.id && it.sourceRef == expense.sourceRef }
        check(!clash) { "duplicate sourceRef ${expense.sourceRef}" }
        map.value += expense.id to expense
    }

    override suspend fun delete(id: ExpenseId) {
        map.value -= id
    }
}

class FakeAccounts : AccountRepository {
    val list = mutableListOf<Account>()

    override fun observeAll(): Flow<List<Account>> = TODO()

    override suspend fun get(id: AccountId) = list.firstOrNull { it.id == id }

    override suspend fun findByWalletLabel(label: String) = list.firstOrNull { !it.archived && it.walletLabel == label }

    override suspend fun upsert(account: Account) {
        list += account
    }
}
