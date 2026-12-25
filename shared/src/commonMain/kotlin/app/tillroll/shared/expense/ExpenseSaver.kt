package app.tillroll.shared.expense

import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountId
import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Source
import app.tillroll.shared.domain.newId
import app.tillroll.shared.domain.toMillis
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** A file to attach on save: a scan, a photo or a PDF. [sha256] is 64 lowercase hex digits of [bytes]. */
class NewAttachment(
    val bytes: ByteArray,
    val mimeType: String,
    val sha256: String,
    val kind: AttachmentKind,
) {
    init {
        require(mimeType in Attachment.EXTENSIONS) { "unsupported type $mimeType" }
        // Every path (scanner, picker, image conversion) ends here, so the cap holds on the bytes actually stored.
        require(bytes.size in 1..MAX_BYTES) { "attachment of ${bytes.size} bytes, limit $MAX_BYTES" }
    }

    companion object {
        /** Large enough for a phone photo or a multi-page invoice; the form's error text names the limit. */
        const val MAX_BYTES = 20_000_000
    }
}

/**
 * Saves the expense form (ADR 0160): a new expense, or an edit of a stored one, which confirms a draft. Attachments
 * in [save]'s `add` are stored with it and `remove` deleted after it. Either the expense and its new attachments are
 * all stored or, on failure, neither is (a cash account created for it stays, and is reused). Removals run last and
 * are best effort: one that fails leaves that file.
 */
class ExpenseSaver(
    private val expenses: ExpenseRepository,
    private val attachments: AttachmentRepository,
    private val accounts: AccountRepository,
    private val now: () -> Instant,
) {
    /**
     * Not cancellable: Back during a save must not leave half of it (Room commits before the cancellation shows),
     * and the save is short.
     *
     * [zone] places a new expense; an edit keeps the expense's own zone. An edit whose date and time the user did
     * not touch keeps the exact stored instant (a Wallet notification's milliseconds), unless [occurrence] is given.
     */
    suspend fun save(
        form: ExpenseForm,
        base: Expense?,
        zone: TimeZone,
        source: Source = Source.MANUAL,
        add: List<NewAttachment> = emptyList(),
        remove: Set<AttachmentId> = emptySet(),
        occurrence: Occurrence? = null,
    ): Expense =
        withContext(NonCancellable) {
            // One save at a time: a failing save's rollback must not restore a snapshot over a later save (PR 33).
            saveLock.withLock { saveLocked(form, base, zone, source, add, remove, occurrence) }
        }

    /**
     * [save] for a caller that already holds [saveLock], so that what it read to pick [base] cannot change
     * before the write (the scan's draft match). Must run under [NonCancellable].
     */
    suspend fun saveLocked(
        form: ExpenseForm,
        base: Expense?,
        zone: TimeZone,
        source: Source = Source.MANUAL,
        add: List<NewAttachment> = emptyList(),
        remove: Set<AttachmentId> = emptySet(),
        occurrence: Occurrence? = null,
    ): Expense {
        check(saveLock.isLocked) { "hold saveLock" }
        return store(form, base, zone, source, add, remove, occurrence)
    }

    private suspend fun store(
        form: ExpenseForm,
        base: Expense?,
        zone: TimeZone,
        source: Source,
        add: List<NewAttachment>,
        remove: Set<AttachmentId>,
        fixed: Occurrence?,
    ): Expense {
        // Before any write, the cash account included.
        require(form.isValid) { "invalid form" }
        val time = now().toMillis()
        // Re-read: the expense may have changed or gone since the form showed it. A deleted one is not brought back.
        val stored = base?.let { requireNotNull(expenses.get(it.id)) { "the expense was deleted" } }
        val occurrence =
            fixed ?: base?.let { b -> stored?.occurrence?.takeIf { form.sameWhen(ExpenseForm.of(b, false)) } }
                ?: requireNotNull(form.occurrence(stored?.occurrence?.zone ?: zone)) { "invalid date or time" }
        val expense = form.toExpense(stored, occurrence, account(form, stored), source, time)
        expenses.upsert(expense)
        val added = mutableListOf<AttachmentId>()
        try {
            for (file in add) {
                val attachment =
                    Attachment(
                        id = AttachmentId(newId()),
                        expenseId = expense.id,
                        kind = file.kind,
                        mimeType = file.mimeType,
                        sizeBytes = file.bytes.size.toLong(),
                        sha256 = file.sha256,
                        addedAt = time,
                    )
                attachments.add(attachment, file.bytes)
                added += attachment.id
            }
        } catch (e: Throwable) {
            // Undo only what this call created (learning 2026-12-16-2.0a): the new files, then the expense row.
            // Each step on its own: a file that cannot be deleted must not stop the expense row's rollback.
            val undo =
                added.map { id -> suspend { attachments.delete(id) } } +
                    suspend { if (stored == null) expenses.delete(expense.id) else expenses.upsert(stored) }
            for (step in undo) runCatching { step() }.exceptionOrNull()?.let(e::addSuppressed)
            throw e
        }
        // Best effort once the expense is saved: a removal that fails leaves that file, and the save still counts,
        // so a retry cannot store the new files twice (review round 1, PR 33).
        runCatching {
            val own = attachments.list(expense.id).mapTo(HashSet()) { it.id }
            remove.filter { it in own }.forEach { runCatching { attachments.delete(it) } }
        }
        return expense
    }

    /**
     * Cash links the one active cash account, created on first use; card keeps the expense's account (a Wallet card)
     * unless that is the cash account, and otherwise has none (the export reads no account as card).
     */
    private suspend fun account(
        form: ExpenseForm,
        stored: Expense?,
    ): AccountId? {
        val current = stored?.accountId?.let { accounts.get(it) }
        if (!form.cash) return if (current?.kind == AccountKind.CASH) null else stored?.accountId
        if (current?.kind == AccountKind.CASH) return current.id
        return cashLock.withLock {
            accounts
                .observeAll()
                .first()
                .firstOrNull { it.kind == AccountKind.CASH && !it.archived }
                ?.id
                // The account's currency is informational (ADR 0050); the first cash expense's is as good as any.
                ?: Account(AccountId(newId()), CASH_NAME, AccountKind.CASH, form.currency, null, false)
                    .also { accounts.upsert(it) }
                    .id
        }
    }

    private fun ExpenseForm.sameWhen(other: ExpenseForm) =
        localDate() == other.localDate() && localTime() == other.localTime()

    companion object {
        private const val CASH_NAME = "Cash"

        // Two saves at once must not create two cash accounts.
        private val cashLock = Mutex()

        // Held by every save, see saveLocked.
        // ponytail: one lock for every save in the process, not per expense; saves take milliseconds.
        val saveLock = Mutex()
    }
}
