package app.tillroll.backup

import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.AccountsFile
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetRepository
import app.tillroll.shared.domain.BudgetsFile
import app.tillroll.shared.domain.CategoriesFile
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryRepository
import app.tillroll.shared.domain.ExpenseFile
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExportFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlin.coroutines.cancellation.CancellationException

/** A file that could not be read or imported, and why. One bad file never stops the others. */
data class Problem(
    val path: String,
    val reason: String,
)

data class ExportReport(
    val expenses: Int,
    val attachmentsWritten: Int,
    /** Attachments already in the folder with the right size: attachment bytes never change, so not rewritten. */
    val attachmentsUnchanged: Int,
    /** Old files of expenses that moved to another month or lost an attachment. */
    val filesDeleted: Int,
)

data class ImportReport(
    val expensesAdded: Int,
    val expensesUpdated: Int,
    val expensesUnchanged: Int,
    /** Expenses changed on the phone after the export was made: the phone's copy is kept (last write wins). */
    val expensesKeptNewer: Int,
    val attachmentsAdded: Int,
    val categoriesAdded: Int,
    val accountsAdded: Int,
    val budgetsAdded: Int,
    val problems: List<Problem>,
)

/** What a folder holds, read and checked without changing anything. [problems] lists every file left out. */
class Scan internal constructor(
    val categories: List<Category>,
    val accounts: List<Account>,
    val budgets: List<Budget>,
    val expenses: List<ExpenseFile>,
    val problems: List<Problem>,
) {
    val isEmpty: Boolean get() = categories.isEmpty() && accounts.isEmpty() && budgets.isEmpty() && expenses.isEmpty()
}

private const val CATEGORIES = "categories.json"
private const val ACCOUNTS = "accounts.json"
private const val BUDGETS = "budgets.json"

private const val ID = "[A-Za-z0-9-]{1,64}"
private val EXPENSE_FILE = Regex("""\d{4}/\d{2}/($ID)\.json""")
private val ATTACHMENT_FILE = Regex("""\d{4}/\d{2}/($ID)\.$ID\.(jpg|png|pdf)""")

/** The expense a layout file belongs to, or null for root files and files that are not ours. */
private fun expenseIdOf(path: String): String? =
    (EXPENSE_FILE.matchEntire(path) ?: ATTACHMENT_FILE.matchEntire(path))?.groupValues?.get(1)

private inline fun <T> attempt(
    problems: MutableList<Problem>,
    path: String,
    block: () -> T,
): T? =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        problems += Problem(path, e.message ?: e.toString())
        null
    }

/** Reads and checks the export in [folder] (ADR 0051, 0120). Changes nothing; reads no attachment bytes. */
suspend fun scan(folder: BackupFolder): Scan =
    withContext(Dispatchers.IO) {
        val problems = mutableListOf<Problem>()
        val listing = folder.list()

        fun <F> decode(
            path: String,
            serializer: KSerializer<F>,
        ): F? =
            attempt(problems, path) {
                val bytes = checkNotNull(folder.read(path)) { "file disappeared while reading" }
                ExportFormat.json.decodeFromString(serializer, bytes.decodeToString(throwOnInvalidSequence = true))
            }

        fun <F, T> root(
            path: String,
            serializer: KSerializer<F>,
            items: (F) -> List<T>,
            id: (T) -> Any,
        ): List<T> {
            if (path !in listing) return emptyList()
            val all = decode(path, serializer)?.let(items) ?: return emptyList()
            return all.distinctBy(id).also {
                if (it.size != all.size) problems += Problem(path, "duplicate ids: only the first of each is imported")
            }
        }

        val categories = root(CATEGORIES, CategoriesFile.serializer(), { it.categories }, { it.id })
        val accounts = root(ACCOUNTS, AccountsFile.serializer(), { it.accounts }, { it.id })
        val budgets = root(BUDGETS, BudgetsFile.serializer(), { it.budgets }, { it.id })

        val found = LinkedHashMap<ExpenseId, Pair<String, ExpenseFile>>()
        for (path in listing.keys.filter { EXPENSE_FILE.matches(it) }.sorted()) {
            val read = decode(path, ExpenseFile.serializer()) ?: continue
            // A file whose name or folder disagrees with its content would be duplicated by the next export.
            val expected = ExportFormat.path(read)
            if (path != expected) {
                problems += Problem(path, "name or folder does not match the expense inside ($expected)")
                continue
            }
            val present =
                read.attachments.filter { a ->
                    val p = ExportFormat.path(read.expense, a)
                    // Size null: the provider does not report it; the SHA-256 check on import still applies.
                    val size = listing[p] ?: if (p in listing) a.sizeBytes else null
                    when (size) {
                        null -> problems += Problem(p, "missing: the expense is imported without it")
                        a.sizeBytes -> return@filter true
                        else -> problems += Problem(p, "$size bytes, expected ${a.sizeBytes}: left out")
                    }
                    false
                }
            val file = ExpenseFile(read.version, read.expense, present)
            val other = found[file.expense.id]
            // The same expense twice (copied folders, a move the last export did not clean): newest wins.
            if (other == null || file.expense.updatedAt > other.second.expense.updatedAt) {
                other?.let { problems += Problem(it.first, "older copy of expense ${file.expense.id}: skipped") }
                found[file.expense.id] = path to file
            } else {
                problems += Problem(path, "older copy of expense ${file.expense.id}: skipped")
            }
        }
        Scan(categories, accounts, budgets, found.values.map { it.second }, problems)
    }

/**
 * Export, import and restore over the frozen repository interfaces (ADR 0050, 0051, 0120).
 *
 * Export mirrors the store into the folder. Import merges a folder into the store without deleting anything:
 * expenses by last write wins on `updatedAt`, categories, accounts and budgets only when the store lacks their id.
 */
class Backup(
    private val expenses: ExpenseRepository,
    private val attachments: AttachmentRepository,
    private val categories: CategoryRepository,
    private val accounts: AccountRepository,
    private val budgets: BudgetRepository,
) {
    suspend fun export(folder: BackupFolder): ExportReport =
        withContext(Dispatchers.IO) {
            val json = ExportFormat.json
            val existing = folder.list()
            // Sorted, so an unchanged store writes the same bytes and a synced folder sees no change.
            val cats = CategoriesFile(ExportFormat.VERSION, categories.observeAll().first().sortedBy { it.id.value })
            val accs = AccountsFile(ExportFormat.VERSION, accounts.observeAll().first().sortedBy { it.id.value })
            val buds = BudgetsFile(ExportFormat.VERSION, budgets.observeAll().first().sortedBy { it.id.value })
            folder.write(CATEGORIES, json.encodeToString(CategoriesFile.serializer(), cats).encodeToByteArray())
            folder.write(ACCOUNTS, json.encodeToString(AccountsFile.serializer(), accs).encodeToByteArray())
            folder.write(BUDGETS, json.encodeToString(BudgetsFile.serializer(), buds).encodeToByteArray())

            val all = expenses.all()
            val wanted = HashSet<String>()
            var written = 0
            var unchanged = 0
            for (e in all) {
                // Attachments before their JSON: an export cut short never lists a file it has not written.
                val kept =
                    attachments.list(e.id).sortedBy { it.id.value }.filter { a ->
                        val path = ExportFormat.path(e, a)
                        // ponytail: same name and size counts as the same file, since attachment bytes never change
                        // for an id. A file damaged in place at the same size is not repaired; import's SHA-256
                        // check reports it. Compare hashes here if that ever happens.
                        if (existing[path] == a.sizeBytes) {
                            unchanged++
                        } else {
                            // Null: deleted since list(); leave it out of this export.
                            val bytes = attachments.read(a.id) ?: return@filter false
                            folder.write(path, bytes)
                            written++
                        }
                        wanted += path
                        true
                    }
                val file = ExpenseFile(ExportFormat.VERSION, e, kept)
                val path = ExportFormat.path(file)
                folder.write(path, json.encodeToString(ExpenseFile.serializer(), file).encodeToByteArray())
                wanted += path
            }
            // Old files of expenses that moved month or lost an attachment. Only for expenses still in the store:
            // a file whose expense the store does not have may be the only copy left (a restore not yet imported,
            // another phone's export), so it is never deleted.
            // ponytail: an expense deleted on the phone keeps its files and comes back on import. Tombstones fix
            // that; Drive sync (phase 4) needs them anyway.
            val ids = all.mapTo(HashSet()) { it.id.value }
            val stale = existing.keys.filter { it !in wanted && expenseIdOf(it) in ids }
            stale.forEach(folder::delete)
            ExportReport(all.size, written, unchanged, stale.size)
        }

    /** Merges the export in [folder] into the store. [found] is a [scan] of the same folder, to skip reading twice. */
    suspend fun import(
        folder: BackupFolder,
        found: Scan? = null,
    ): ImportReport {
        val s = found ?: scan(folder)
        return withContext(Dispatchers.IO) {
            val problems = s.problems.toMutableList()
            var categoriesAdded = 0
            var accountsAdded = 0
            var budgetsAdded = 0
            for (c in s.categories) {
                if (categories.get(c.id) == null && attempt(problems, CATEGORIES) { categories.upsert(c) } != null) {
                    categoriesAdded++
                }
            }
            for (a in s.accounts) {
                if (accounts.get(a.id) == null && attempt(problems, ACCOUNTS) { accounts.upsert(a) } != null) {
                    accountsAdded++
                }
            }
            val budgetIds = budgets.observeAll().first().mapTo(HashSet()) { it.id }
            for (b in s.budgets) {
                // Fails on a budget with another id for the same category and currency: reported, the phone's kept.
                if (b.id !in budgetIds && attempt(problems, BUDGETS) { budgets.upsert(b) } != null) budgetsAdded++
            }

            var added = 0
            var updated = 0
            var same = 0
            var keptNewer = 0
            var attachmentsAdded = 0
            for (file in s.expenses) {
                val e = file.expense
                val jsonPath = ExportFormat.path(file)
                val local = expenses.get(e.id)
                when {
                    local == null -> {
                        attempt(problems, jsonPath) { expenses.upsert(e) }?.let { added++ } ?: continue
                    }

                    local.updatedAt > e.updatedAt -> {
                        keptNewer++
                        continue
                    }

                    local == e -> {
                        same++
                    }

                    else -> {
                        attempt(problems, jsonPath) { expenses.upsert(e) }?.let { updated++ } ?: continue
                    }
                }
                val localAttachments = attachments.list(e.id).associateBy { it.id }
                for (a in file.attachments) {
                    val path = ExportFormat.path(e, a)
                    val mine = localAttachments[a.id]
                    if (mine != null) {
                        if (mine !=
                            a
                        ) {
                            problems += Problem(path, "differs from the phone's attachment: the phone's kept")
                        }
                        continue
                    }
                    attempt(problems, path) {
                        // add() checks size and SHA-256 and changes nothing when they do not match.
                        attachments.add(a, checkNotNull(folder.read(path)) { "file disappeared while reading" })
                        attachmentsAdded++
                    }
                }
            }
            ImportReport(
                expensesAdded = added,
                expensesUpdated = updated,
                expensesUnchanged = same,
                expensesKeptNewer = keptNewer,
                attachmentsAdded = attachmentsAdded,
                categoriesAdded = categoriesAdded,
                accountsAdded = accountsAdded,
                budgetsAdded = budgetsAdded,
                problems = problems,
            )
        }
    }
}
