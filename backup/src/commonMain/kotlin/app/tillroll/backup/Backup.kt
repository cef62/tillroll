package app.tillroll.backup

import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.AccountsFile
import app.tillroll.shared.domain.Attachment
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
    /** Old copies of files this export wrote elsewhere (an expense that moved to another month). */
    val filesDeleted: Int,
    /** Expenses left out of this export (an attachment that no longer reads); their old files stay. */
    val problems: List<Problem>,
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
    /** The same expenses with every attachment their JSON lists, present or not: export carries these. */
    internal val listed: List<ExpenseFile> = expenses,
    /** Root and expense JSON files that could not be read or used: export must not overwrite or delete them. */
    internal val unusable: Set<String> = emptySet(),
    /** At least one export file was read, even if it lists nothing (the export of an empty store). */
    internal val recognized: Boolean = expenses.isNotEmpty(),
) {
    val isEmpty: Boolean get() = categories.isEmpty() && accounts.isEmpty() && budgets.isEmpty() && expenses.isEmpty()

    /** No export here at all: restore must not erase anything for it. */
    val hasNoExport: Boolean get() = !recognized
}

private const val CATEGORIES = "categories.json"
private const val ACCOUNTS = "accounts.json"
private const val BUDGETS = "budgets.json"

private const val ID = "[A-Za-z0-9-]{1,64}"
private val EXPENSE_FILE = Regex("""\d{4}/\d{2}/($ID)\.json""")
private val ATTACHMENT_FILE = Regex("""\d{4}/\d{2}/($ID)\.($ID)\.(jpg|png|pdf)""")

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
    withContext(Dispatchers.IO) { read(folder, folder.list(), mutableListOf()) }

private fun read(
    folder: BackupFolder,
    listing: Map<String, Long?>,
    problems: MutableList<Problem>,
): Scan {
    val unusable = HashSet<String>()
    var recognized = false

    fun <F> decode(
        path: String,
        serializer: KSerializer<F>,
    ): F? =
        attempt(problems, path) {
            val bytes = checkNotNull(folder.read(path)) { "file disappeared while reading" }
            ExportFormat.json.decodeFromString(serializer, bytes.decodeToString(throwOnInvalidSequence = true))
        }.also { if (it == null) unusable += path }

    fun <F, T> root(
        path: String,
        serializer: KSerializer<F>,
        items: (F) -> List<T>,
        id: (T) -> Any,
    ): List<T> {
        if (path !in listing) return emptyList()
        val all = decode(path, serializer)?.let(items) ?: return emptyList()
        recognized = true
        return all.distinctBy(id).also {
            if (it.size != all.size) problems += Problem(path, "duplicate ids: only the first of each is imported")
        }
    }

    val categories = root(CATEGORIES, CategoriesFile.serializer(), { it.categories }, { it.id })
    val accounts = root(ACCOUNTS, AccountsFile.serializer(), { it.accounts }, { it.id })
    val budgets = root(BUDGETS, BudgetsFile.serializer(), { it.budgets }, { it.id })

    val found = LinkedHashMap<ExpenseId, Pair<String, ExpenseFile>>()
    val listed = HashMap<ExpenseId, ExpenseFile>()
    // A JSON in a month folder under another name ("e1 (1).json" from a copy) is not imported: say so.
    listing.keys
        .filter { it.count { c -> c == '/' } == 2 && it.endsWith(".json") && !EXPENSE_FILE.matches(it) }
        .forEach { problems += Problem(it, "not named <expense id>.json: ignored") }
    for (path in listing.keys.filter { EXPENSE_FILE.matches(it) }.sorted()) {
        val read = decode(path, ExpenseFile.serializer()) ?: continue
        // A file whose name or folder disagrees with its content would be duplicated by the next export.
        val expected = ExportFormat.path(read)
        if (path != expected) {
            problems += Problem(path, "name or folder does not match the expense inside ($expected)")
            unusable += path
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
        // Export carries the attachments of every copy: deleting an older copy must not orphan a photo only it lists.
        val also = listed[file.expense.id]?.attachments.orEmpty()
        if (other == null || file.expense.updatedAt > other.second.expense.updatedAt) {
            other?.let { problems += Problem(it.first, "older copy of expense ${file.expense.id}: skipped") }
            found[file.expense.id] = path to file
            listed[file.expense.id] = read.copy(attachments = union(read.attachments, also))
        } else {
            problems += Problem(path, "older copy of expense ${file.expense.id}: skipped")
            val chosen = listed.getValue(file.expense.id)
            listed[file.expense.id] = chosen.copy(attachments = union(chosen.attachments, read.attachments))
        }
    }
    val expenses = found.values.map { it.second }
    return Scan(
        categories,
        accounts,
        budgets,
        expenses,
        problems,
        expenses.map { listed.getValue(it.expense.id) },
        unusable,
        recognized || expenses.isNotEmpty(),
    )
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
            val problems = mutableListOf<Problem>()
            val existing = folder.list()
            // The folder's current export, read to keep what the store lacks. A file that could not be read (a
            // provider error, a damaged file, a newer app's version) may hold data found nowhere else: it is
            // neither overwritten nor deleted, and reported, until a later export can read it.
            val readProblems = mutableListOf<Problem>()
            val old = read(folder, existing, readProblems)
            problems +=
                readProblems.filter { it.path in old.unusable }.map {
                    it.copy(
                        reason = "not overwritten: ${it.reason}",
                    )
                }
            val blocked = old.unusable.mapNotNullTo(HashSet()) { EXPENSE_FILE.matchEntire(it)?.groupValues?.get(1) }

            // Root files keep the folder's entries the store lacks (a fresh install exporting into the old folder
            // must not drop the categories its old expenses point at); the store wins for ids it has. Sorted by id,
            // so an unchanged store writes the same bytes and a synced folder sees no change.
            // [key] is any other unique key: a folder entry that clashes with the store on it (a budget replaced by
            // one with another id for the same category and currency) is the store's old version, so it is dropped.
            fun <T> merge(
                store: List<T>,
                folder: List<T>,
                id: (T) -> String,
                key: (T) -> Any = id,
            ): List<T> {
                val ids = store.mapTo(HashSet(), id)
                val keys = store.mapTo(HashSet(), key)
                return (store + folder.filter { id(it) !in ids && key(it) !in keys }).sortedBy(id)
            }
            val cats = merge(categories.observeAll().first(), old.categories, { it.id.value })
            val accs = merge(accounts.observeAll().first(), old.accounts, { it.id.value })
            val buds =
                merge(budgets.observeAll().first(), old.budgets, { it.id.value }) {
                    it.categoryId to it.monthlyLimit.currency
                }

            fun <F> put(
                path: String,
                serializer: KSerializer<F>,
                value: F,
            ) {
                if (path !in
                    old.unusable
                ) {
                    folder.write(path, json.encodeToString(serializer, value).encodeToByteArray())
                }
            }
            put(CATEGORIES, CategoriesFile.serializer(), CategoriesFile(ExportFormat.VERSION, cats))
            put(ACCOUNTS, AccountsFile.serializer(), AccountsFile(ExportFormat.VERSION, accs))
            put(BUDGETS, BudgetsFile.serializer(), BudgetsFile(ExportFormat.VERSION, buds))

            val oldFiles = old.listed.associateBy { it.expense.id }
            val all = expenses.all()
            val wanted = HashSet<String>()
            // "<expense id>.<attachment id>" written by this export: an old file of one at another path is stale.
            val exportedAttachments = HashSet<String>()
            val failed = HashSet<String>()
            var written = 0
            var unchanged = 0
            for (e in all) {
                attempt(problems, ExportFormat.folder(e.occurrence) + "/${e.id}.json") {
                    check(e.id.value !in blocked) { "left out: a file of this expense in the folder could not be read" }
                    val mine = attachments.list(e.id).sortedBy { it.id.value }
                    // Attachments the folder lists for this expense but the store lacks (an import that could not
                    // add them, disk full, a file still syncing): carried over with their entry even when the file
                    // is missing or damaged, so an export never drops the only copy of a photo; import reports them.
                    // ponytail: an attachment deleted on the phone is carried too and comes back on import, like a
                    // deleted expense; tombstones fix both.
                    val mineIds = mine.mapTo(HashSet()) { it.id }
                    val carried = oldFiles[e.id]?.attachments.orEmpty().filter { it.id !in mineIds }
                    val kept = mutableListOf<Attachment>()
                    // Attachments whose file is at its path after this export: only their copies elsewhere are stale.
                    val placed = mutableListOf<Attachment>()
                    for (a in mine + carried) {
                        val path = ExportFormat.path(e, a)
                        // ponytail: same name and size counts as the same file, since attachment bytes never change
                        // for an id. A file damaged in place at the same size is not repaired; import's SHA-256 check
                        // reports it. Compare hashes here if that ever happens.
                        if (existing[path] == a.sizeBytes) {
                            unchanged++
                            placed += a
                        } else if (a.id in mineIds) {
                            // Null: deleted since list(); leave it out of this export.
                            val bytes = attachments.read(a.id) ?: continue
                            // A short read must not stand in for the attachment: other copies would be deleted.
                            if (bytes.size.toLong() == a.sizeBytes) {
                                folder.write(path, bytes)
                                written++
                                placed += a
                            }
                        } else {
                            // Carried and not at its path with its size (the expense moved month, the file arrived
                            // late in another month folder, an earlier copy was cut short): copy it from a file of
                            // the right size anywhere in the folder. None: the entry stays, nothing is copied, and no
                            // file named like it is deleted, since any of them may be the one still syncing.
                            val name = "/${e.id}.${a.id}.${a.extension}"
                            // Size null: the provider does not report it, so the read is checked instead. A candidate
                            // whose read fails is skipped for the next one.
                            val good =
                                existing.entries
                                    .filter { (p, size) -> (size == null || size == a.sizeBytes) && p.endsWith(name) }
                                    .filter { ATTACHMENT_FILE.matches(it.key) }
                                    .firstNotNullOfOrNull { (p, _) ->
                                        val b = attempt(mutableListOf(), p) { folder.read(p) }
                                        if (b != null && b.size.toLong() == a.sizeBytes) p to b else null
                                    }
                            if (good != null) {
                                // Already at its path: never rewrite the only copy in place ("wt" truncates first).
                                if (good.first != path) folder.write(path, good.second)
                                placed += a
                            }
                        }
                        kept += a
                    }
                    // Attachments before their JSON: an export cut short never lists a file it has not written.
                    val file = ExpenseFile(ExportFormat.VERSION, e, kept.sortedBy { it.id.value })
                    val path = ExportFormat.path(file)
                    put(path, ExpenseFile.serializer(), file)
                    placed.forEach {
                        wanted += ExportFormat.path(e, it)
                        exportedAttachments += "${e.id}.${it.id}"
                    }
                    wanted += path
                } ?: failed.add(e.id.value)
            }
            // Old copies of what this export wrote elsewhere: the JSON of an expense that moved month, and the
            // attachment files that moved with it. Nothing else is deleted: a file whose expense or attachment this
            // export did not write may be the only copy left.
            val done = all.mapTo(HashSet()) { it.id.value } - failed
            val stale =
                existing.keys.filter { path ->
                    path !in wanted &&
                        (
                            EXPENSE_FILE.matchEntire(path)?.groupValues?.get(1) in done ||
                                ATTACHMENT_FILE
                                    .matchEntire(
                                        path,
                                    )?.let { "${it.groupValues[1]}.${it.groupValues[2]}" } in
                                exportedAttachments
                        )
                }
            stale.forEach(folder::delete)
            ExportReport(all.size - failed.size, written, unchanged, stale.size, problems)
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
                // ponytail: get then upsert is not atomic; a save between them (the scan screen confirming a draft)
                // can lose to an older file. Restore imports into a store nothing else writes; a manual import in a
                // running app needs a conditional upsert in ExpenseRepository (a contract change) or a write lock.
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

private fun union(
    first: List<Attachment>,
    second: List<Attachment>,
): List<Attachment> = first + second.filter { a -> first.none { it.id == a.id } }
