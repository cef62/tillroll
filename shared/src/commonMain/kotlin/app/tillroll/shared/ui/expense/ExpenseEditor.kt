package app.tillroll.shared.ui.expense

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.CategoryRepository
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.newId
import app.tillroll.shared.expense.ExpenseForm
import app.tillroll.shared.expense.ExpenseSaver
import app.tillroll.shared.expense.NewAttachment
import app.tillroll.shared.ui.components.AttachmentItem
import app.tillroll.shared.ui.components.EmptyState
import app.tillroll.shared.ui.components.PreviewPage
import app.tillroll.shared.ui.components.PreviewRenderer
import app.tillroll.shared.ui.components.ScreenScaffold
import app.tillroll.shared.ui.components.TillrollIcons
import app.tillroll.shared.ui.rememberClosing
import app.tillroll.shared.ui.rememberRetained
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Instant

/** One file in the form's list: stored ([id] set) or picked in this edit. */
data class ProofItem(
    val key: String,
    val kind: AttachmentKind,
    val mimeType: String,
    val sizeBytes: Long,
    /** Identifies the content, for its preview. */
    val sha256: String,
)

/**
 * Add, edit, or confirm a Google Pay draft (ADR 0160): [expenseId] null adds a new expense. Saving confirms. The
 * category follows [suggest] (the 2C learner, ADR 0100) until the user picks one; [pickProof] opens the platform's
 * file picker for a photo or PDF and returns null when cancelled; [previews] draws the attached files. Unsaved work
 * survives the app lock (ADR 0161). [onDone] leaves the screen after a save, or on Back.
 */
@Composable
fun ExpenseEditor(
    expenseId: ExpenseId?,
    expenses: ExpenseRepository,
    attachments: AttachmentRepository,
    categories: CategoryRepository,
    accounts: AccountRepository,
    suggest: suspend (merchant: String) -> CategoryId?,
    pickProof: suspend (AttachmentKind) -> NewAttachment?,
    previews: PreviewRenderer,
    onDone: () -> Unit,
    now: () -> Instant = { Clock.System.now() },
    zone: TimeZone = TimeZone.currentSystemDefault(),
) {
    val key = "expense-editor:${expenseId?.value}"
    val state = rememberRetained(key) { EditorState() }
    val close = rememberClosing(key, onDone)
    val scope = rememberCoroutineScope()
    val allCategories by categories.observeAll().collectAsState(emptyList())

    LaunchedEffect(state) {
        if (state.loaded) return@LaunchedEffect
        val base = expenseId?.let { expenses.get(it) }
        if (expenseId != null && base == null) {
            state.gone = true
        } else {
            val cash = base?.accountId?.let { accounts.get(it) }?.kind == AccountKind.CASH
            // Every read first: the form becomes editable only once loading cannot be cut short and repeated.
            val files = base?.let { attachments.list(it.id) }.orEmpty()
            state.base = base
            state.existing = files
            state.form = base?.let { ExpenseForm.of(it, cash) } ?: ExpenseForm.new(now().toLocalDateTime(zone).date)
        }
        state.loaded = true
    }
    LaunchedEffect(state.done) { if (state.done) close() }

    val form = state.form
    SuggestCategory(form, suggest) { state.form = it(state.form) }

    val title =
        when {
            expenseId == null -> ExpenseStrings.ADD_TITLE
            state.base?.status == ExpenseStatus.DRAFT -> ExpenseStrings.CONFIRM_TITLE
            else -> ExpenseStrings.EDIT_TITLE
        }
    when {
        state.gone -> {
            Message(title, ExpenseStrings.GONE, close)
        }

        form == null -> {
            Message(title, ExpenseStrings.LOADING, close)
        }

        else -> {
            ExpenseFormScreen(
                title = title,
                form = form,
                onFormChange = {
                    state.form = it
                    state.saveFailed = false
                },
                categories = shownCategories(allCategories, form.categoryId),
                onAddCategory = add@{ name ->
                    // One thing at a time: a second operation's end must not clear the first one's busy flag.
                    if (state.busy || state.saving) return@add
                    state.busy = true
                    scope.launch {
                        try {
                            val id = findOrAddCategory(categories, allCategories, name)
                            if (id == null) state.saveFailed = true
                            state.form = state.form?.copy(categoryId = id ?: return@launch, categoryChosen = true)
                        } finally {
                            state.busy = false
                        }
                    }
                },
                proofs = state.proofs(),
                onAddProof = { kind -> if (!state.busy) scope.pick(state, kind, pickProof) },
                onRemoveProof = state::remove,
                preview = { proof, page, maxPixels ->
                    // By content, not by key: a new file's key is its place in the list, which shifts on a removal.
                    val bytes =
                        state.added.firstOrNull { it.sha256 == proof.sha256 }?.bytes
                            ?: state.existing
                                .firstOrNull { it.sha256 == proof.sha256 }
                                ?.let { attachments.read(it.id) }
                    bytes?.let { previews.render(it, proof.mimeType, page, maxPixels) }
                },
                saving = state.saving,
                saveFailed = state.saveFailed,
                pickFailed = state.pickFailed,
                onSave = save@{
                    // A file still being read, or a category still being added, would be missing from the save.
                    if (state.saving || state.busy || !form.isValid) return@save
                    // A date and time valid as text can still fall outside the domain's years in the expense's zone.
                    if (form.occurrence(state.base?.occurrence?.zone ?: zone) == null) {
                        state.saveFailed = true
                        return@save
                    }
                    state.saving = true
                    scope.launch {
                        try {
                            // The bookkeeping is part of the save: if the lock cancels this coroutine, a retry must
                            // edit the saved expense, not add it again.
                            withContext(NonCancellable) {
                                val saver = ExpenseSaver(expenses, attachments, accounts, now)
                                val saved =
                                    saver.save(
                                        form,
                                        state.base,
                                        zone,
                                        add = state.added,
                                        remove = state.removed,
                                    )
                                // Committed: a failed re-read must not offer to save it again (review round 2).
                                state.saved(saved, runCatching { attachments.list(saved.id) }.getOrDefault(emptyList()))
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            state.saveFailed = true
                        } finally {
                            state.saving = false
                        }
                    }
                },
                onBack = close,
            )
        }
    }
}

/**
 * While the category is not the user's choice, follows the shop name: the suggestion shows in the field. [onSuggested]
 * gets an update to apply to the form as it is then, which keeps edits made during the lookup.
 */
@Composable
fun SuggestCategory(
    form: ExpenseForm?,
    suggest: suspend (String) -> CategoryId?,
    onSuggested: ((ExpenseForm?) -> ExpenseForm?) -> Unit,
) {
    val merchant = form?.merchant ?: return
    val open = !form.categoryChosen
    LaunchedEffect(merchant, open) {
        if (!open) return@LaunchedEffect
        // Typing: wait for a pause instead of looking up every letter.
        delay(SUGGEST_DELAY_MS)
        val suggestion = runCatching { suggest(merchant) }.getOrNull()
        onSuggested { current ->
            current?.takeIf { !it.categoryChosen && it.merchant == merchant }?.copy(categoryId = suggestion) ?: current
        }
    }
}

private const val SUGGEST_DELAY_MS = 300L

/** Active categories by name, plus [selected] when it was archived since: what the category chips show. */
fun shownCategories(
    all: List<Category>,
    selected: CategoryId?,
) = all.filter { !it.archived || it.id == selected }.sortedBy { it.name.lowercase() }

/**
 * The active category named [name] (any case) in [all], or a new one stored in [repository]; null when storing it
 * failed (the caller says so instead of crashing the screen).
 */
suspend fun findOrAddCategory(
    repository: CategoryRepository,
    all: List<Category>,
    name: String,
): CategoryId? {
    all.firstOrNull { !it.archived && it.name.equals(name, ignoreCase = true) }?.let { return it.id }
    val category = Category(CategoryId(newId()), name, null, archived = false)
    return try {
        repository.upsert(category)
        category.id
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}

private fun CoroutineScope.pick(
    state: EditorState,
    kind: AttachmentKind,
    pickProof: suspend (AttachmentKind) -> NewAttachment?,
) = launch {
    state.pickFailed = false
    state.busy = true
    try {
        pickProof(kind)?.let { state.added = state.added + it }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        state.pickFailed = true
    } finally {
        state.busy = false
    }
}

/** The editor's state, kept across the app lock. */
private class EditorState {
    var loaded by mutableStateOf(false)
    var gone by mutableStateOf(false)
    var done by mutableStateOf(false)
    var base by mutableStateOf<Expense?>(null)
    var form by mutableStateOf<ExpenseForm?>(null)
    var existing by mutableStateOf(emptyList<Attachment>())
    var removed by mutableStateOf(emptySet<AttachmentId>())
    var added by mutableStateOf(emptyList<NewAttachment>())
    var saving by mutableStateOf(false)
    var saveFailed by mutableStateOf(false)
    var pickFailed by mutableStateOf(false)

    /** A file is being picked and read, or a category added: Save waits. */
    var busy by mutableStateOf(false)

    fun proofs(): List<ProofItem> =
        existing.filter { it.id !in removed }.map {
            ProofItem(
                it.id.value,
                it.kind,
                it.mimeType,
                it.sizeBytes,
                it.sha256,
            )
        } +
            added.mapIndexed { i, a -> ProofItem("$NEW$i", a.kind, a.mimeType, a.bytes.size.toLong(), a.sha256) }

    fun remove(key: String) {
        val index = key.removePrefix(NEW).toIntOrNull()
        if (key.startsWith(NEW) && index != null) {
            added = added.filterIndexed { i, _ -> i != index }
        } else {
            removed = removed + AttachmentId(key)
        }
    }

    fun saved(
        expense: Expense,
        files: List<Attachment>,
    ) {
        base = expense
        existing = files
        added = emptyList()
        removed = emptySet()
        done = true
    }

    private companion object {
        // Not a valid attachment id (ids are UUID-like), so the two kinds of key never collide.
        const val NEW = "new:"
    }
}

/**
 * The add/edit form, stateless so each state can be shown and screenshot-tested alone. Save stays enabled (a
 * disabled button's text fails the contrast check and tells nothing); [onSave] is called only for a valid form.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpenseFormScreen(
    title: String,
    form: ExpenseForm,
    onFormChange: (ExpenseForm) -> Unit,
    categories: List<Category>,
    onAddCategory: (String) -> Unit,
    proofs: List<ProofItem>,
    onAddProof: (AttachmentKind) -> Unit,
    onRemoveProof: (String) -> Unit,
    preview: suspend (ProofItem, page: Int, maxPixels: Int) -> PreviewPage?,
    saving: Boolean,
    saveFailed: Boolean,
    pickFailed: Boolean,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    ScreenScaffold(title, onBack = onBack) { padding ->
        Column(
            Modifier
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpenseFields(form, onFormChange, categories, onAddCategory)
            Text(ExpenseStrings.PROOFS, style = MaterialTheme.typography.titleSmall)
            if (proofs.isEmpty()) {
                Text(ExpenseStrings.NO_PROOFS, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            proofs.forEach { proof ->
                val file = ExpenseStrings.file(proof.kind, proof.mimeType, proof.sizeBytes)
                key(proof.sha256) {
                    AttachmentItem(
                        title = file,
                        load = { page, maxPixels -> preview(proof, page, maxPixels) },
                        trailing = {
                            // Each Remove names its file, so TalkBack (and ATF's duplicate check) can tell them apart.
                            TextButton(
                                onClick = { onRemoveProof(proof.key) },
                                enabled = !saving,
                                modifier = Modifier.semantics { contentDescription = "${ExpenseStrings.REMOVE} $file" },
                            ) {
                                Text(ExpenseStrings.REMOVE)
                            }
                        },
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(AttachmentKind.RECEIPT, AttachmentKind.INVOICE, AttachmentKind.PROOF).forEach { kind ->
                    AssistChip(
                        onClick = { onAddProof(kind) },
                        enabled = !saving,
                        label = { Text(ExpenseStrings.addKind(kind)) },
                    )
                }
            }
            if (pickFailed) Text(ExpenseStrings.PICK_FAILED, color = MaterialTheme.colorScheme.error)
            if (saveFailed) Text(ExpenseStrings.SAVE_FAILED, color = MaterialTheme.colorScheme.error)
            Button(
                onClick = { if (form.isValid) onSave() },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(ExpenseStrings.SAVE) }
        }
    }
}

@Composable
private fun Message(
    title: String,
    body: String,
    onBack: () -> Unit,
) {
    ScreenScaffold(title, onBack = onBack) { padding ->
        EmptyState(TillrollIcons.Expenses, title, body, Modifier.padding(padding))
    }
}
