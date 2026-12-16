package app.tillroll.capture

import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Source
import app.tillroll.shared.domain.newId
import app.tillroll.shared.domain.toMillis
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Instant

/** The fields of a posted notification that capture reads; the Android listener copies them from the system. */
@Serializable
data class WalletNotification(
    val packageName: String,
    val key: String,
    val postTime: Long,
    val channel: String?,
    val title: String?,
    val text: String?,
    /** The phone's IANA zone when the notification came, so a retried payment keeps its date (null: retry's zone). */
    val zone: String? = null,
) {
    /** The draft's [Expense.sourceRef]: one payment is one notification key and post time (ADR 0030). */
    val sourceRef: String get() = "wallet:$key:$postTime"
}

/**
 * Turns Wallet notifications into draft expenses (ADR 0080). [testSource] is a (package, channel) pair that is read
 * like Wallet: debug builds pass their own package and a test channel so a device test can post fake payments;
 * release builds pass null. Only that channel, so the app's other notifications (reminders, alerts) never count.
 */
class WalletCapture(
    rules: WalletRules,
    private val expenses: ExpenseRepository,
    private val accounts: AccountRepository,
    private val testSource: Pair<String, String>? = null,
    private val zone: () -> TimeZone = { TimeZone.currentSystemDefault() },
    private val clock: Clock = Clock.System,
) {
    private val rules = rules
    private val parser = WalletParser(rules)

    // The same notification arrives twice when the listener reconnects (the replay of active notifications) while a
    // post is in flight: check and insert under one lock so only one draft is made.
    private val lock = Mutex()

    private fun WalletNotification.timeZone() = zone?.let { runCatching { TimeZone.of(it) }.getOrNull() }

    sealed interface Outcome {
        data class Created(
            val expense: Expense,
        ) : Outcome

        /** A draft for this notification already exists. */
        data object Duplicate : Outcome

        /** Not a source of payments: another app, or a Wallet channel that never carries one. */
        data object Ignored : Outcome

        /** A Wallet notification that no template reads: either not a payment or a changed format. */
        data object Unparsed : Outcome
    }

    /** Whether [packageName] and [channel] can carry a payment; cheap, so the listener filters with it first. */
    fun reads(
        packageName: String,
        channel: String?,
    ) = rules.reads(packageName, channel) || (testSource != null && testSource == packageName to channel)

    suspend fun capture(n: WalletNotification): Outcome {
        if (!reads(n.packageName, n.channel)) return Outcome.Ignored
        val payment = parser.parse(n.title, n.text) ?: return Outcome.Unparsed
        return lock.withLock {
            if (expenses.findBySourceRef(Source.GOOGLE_PAY, n.sourceRef) != null) return@withLock Outcome.Duplicate
            val now = clock.now().toMillis()
            val draft =
                Expense(
                    id = ExpenseId(newId()),
                    amount = payment.amount,
                    converted = null,
                    // The post time, seen in the phone's zone: the phone is where the card was tapped.
                    occurrence = Occurrence.of(Instant.fromEpochMilliseconds(n.postTime), n.timeZone() ?: zone()),
                    merchant = payment.merchant,
                    categoryId = null,
                    accountId = payment.card?.let { accounts.findByWalletLabel(it) }?.id,
                    source = Source.GOOGLE_PAY,
                    sourceRef = n.sourceRef,
                    status = ExpenseStatus.DRAFT,
                    note = "",
                    reimbursement = null,
                    returnBy = null,
                    warrantyUntil = null,
                    createdAt = now,
                    updatedAt = now,
                )
            expenses.upsert(draft)
            Outcome.Created(draft)
        }
    }
}
