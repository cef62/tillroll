package app.tillroll.tripexport

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.tillroll.shared.domain.AccountRepository
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentRepository
import app.tillroll.shared.domain.CategoryRepository
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.ExpenseRepository
import app.tillroll.tripexport.ui.ExportDone
import app.tillroll.tripexport.ui.RateField
import app.tillroll.tripexport.ui.TripExportScreen
import app.tillroll.tripexport.ui.TripExportUi
import app.tillroll.tripexport.ui.TripStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

/** The two directions the rate fields show, in this order. Only the ones the export needs are checked. */
private val PAIRS = listOf(Currency.EUR to Currency.USD, Currency.USD to Currency.EUR)

/**
 * Trip export on the real store (ADR 0170). [onShare] gets the written files (CSV first, then the zip) and opens the
 * share sheet; the app shell owns the FileProvider. [beforePicker] runs right before the template file picker opens
 * (the shell grants the app lock its longer allowance for a returning activity).
 */
@Composable
fun TripExportRoute(
    expenses: ExpenseRepository,
    categories: CategoryRepository,
    accounts: AccountRepository,
    attachments: AttachmentRepository,
    onShare: (List<File>) -> Unit,
    onClose: () -> Unit,
    beforePicker: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("trip_export", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val today = remember { Clock.System.todayIn(TimeZone.currentSystemDefault()) }
    var from by remember {
        mutableStateOf(prefs.getString("from", null) ?: LocalDate(today.year, today.month, 1).toString())
    }
    var to by remember { mutableStateOf(prefs.getString("to", null) ?: today.toString()) }
    var templates by remember { mutableStateOf(TemplateFiles(context).all()) }
    var selected by remember {
        mutableStateOf(templates.indexOfFirst { it.name == prefs.getString("template", null) }.coerceAtLeast(0))
    }
    var templateMessage by remember { mutableStateOf<String?>(null) }
    var rates by remember {
        mutableStateOf(
            PAIRS.map { (a, b) ->
                val saved = prefs.getString("rate_${a}_$b", null)
                RateField(
                    TripStrings.rateLabel(a.name, b.name),
                    saved.orEmpty(),
                    if (saved ==
                        null
                    ) {
                        NOT_SET
                    } else {
                        LAST_USED
                    },
                )
            },
        )
    }
    var trip by remember { mutableStateOf<Trip?>(null) }
    var tripRange by remember { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // Kept apart from [error] so Export or a rate refresh cannot hide it; cleared only by a successful load.
    var loadError by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<Pair<ExportDone, List<File>>?>(null) }
    var showErrors by remember { mutableStateOf(false) }

    val fromDate = parseDate(from)
    val toDate = parseDate(to)
    val rangeOk = fromDate != null && toDate != null && toDate >= fromDate

    // Re-read the selection when the range changes; a short pause so typing a date does not query every key.
    LaunchedEffect(fromDate, toDate) {
        trip = null
        if (!rangeOk) return@LaunchedEffect
        delay(300)
        // A store read can fail (store closed by a restore, disk error): say so instead of crashing the app.
        try {
            trip =
                withContext(Dispatchers.IO) {
                    loadTrip(expenses, categories, accounts, attachments, fromDate, toDate)
                }
            tripRange = fromDate to toDate
            loadError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = "Your expenses could not be read: ${e::class.simpleName}. Go back and open Trip export again."
        }
    }

    suspend fun refreshRate(force: Boolean): Boolean {
        val before = rates
        val ecb = withContext(Dispatchers.IO) { runCatching { fetchEcb() }.getOrNull() } ?: return false
        val source = "ECB rate of ${ecb.date}"
        val fetched = listOf(ecb.usdPerEur, ecb.usdPerEur.inverse())
        // Field by field: one edited while the fetch ran keeps its text, and so does one typed before the fetch on
        // open; the other field still gets the ECB rate, so a mixed-currency export is not left without it.
        val updated =
            rates.mapIndexed { i, r ->
                if (r != before[i] || (!force && r.source == TYPED)) {
                    r
                } else {
                    r.copy(text = fetched[i].toString(), source = source, error = null)
                }
            }
        if (updated != rates) {
            rates = updated
            // A finished export used the old rates: it must not be shared as if it matched the fields.
            done = null
        }
        return true
    }

    // Network only here: one public file, nothing about the user is sent (ADR 0170). Offline keeps the last rate.
    LaunchedEffect(Unit) { refreshRate(force = false) }

    val template = templates[selected]
    val needed = trip?.let { neededRates(template, it.rows) } ?: emptySet()
    val parsed = rates.map { Rate.parse(it.text) }
    val shownRates =
        rates.mapIndexed { i, r ->
            r.copy(error = if (showErrors && PAIRS[i] in needed && parsed[i] == null) TripStrings.BAD_RATE else null)
        }

    val pickTemplate =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri ?: return@rememberLauncherForActivityResult
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { TemplateFiles(context).add(uri) } }
                result
                    .onSuccess { t ->
                        templates = TemplateFiles(context).all()
                        selected = templates.indexOfFirst { Templates.sameName(it.name, t.name) }.coerceAtLeast(0)
                        templateMessage = "Added \"${t.name}\""
                        done = null
                    }.onFailure {
                        templateMessage = (it as? TemplateException)?.message ?: "The file could not be read"
                    }
            }
        }

    TripExportScreen(
        state =
            TripExportUi(
                from = from,
                to = to,
                fromError = if (fromDate == null && (showErrors || from.isNotEmpty())) TripStrings.BAD_DATE else null,
                toError =
                    when {
                        toDate == null && (showErrors || to.isNotEmpty()) -> TripStrings.BAD_DATE
                        fromDate != null && toDate != null && toDate < fromDate -> TripStrings.TO_BEFORE_FROM
                        else -> null
                    },
                templates = templates.map { it.name },
                selected = selected,
                templateMessage = templateMessage,
                rates = shownRates,
                summary = trip?.let { TripStrings.summary(it.rows.size, it.receiptCount, it.draftsLeftOut) } ?: "",
                busy = busy,
                error = loadError ?: error,
                done = done?.first,
            ),
        onFrom = {
            from = it
            done = null
        },
        onTo = {
            to = it
            done = null
        },
        onTemplate = {
            selected = it
            done = null
        },
        onAddTemplate = {
            beforePicker()
            pickTemplate.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        },
        onRate = { i, text ->
            rates = rates.toMutableList().also { it[i] = it[i].copy(text = text, source = TYPED) }
            done = null
        },
        onRefreshRate = refresh@{
            // Set before launching: a second tap queued before recomposition must not start a second operation.
            if (busy) return@refresh
            busy = true
            scope.launch {
                error =
                    if (refreshRate(
                            force = true,
                        )
                    ) {
                        null
                    } else {
                        "No ECB rate: you seem to be offline. Type the rate, or try again later."
                    }
                busy = false
            }
        },
        onExport = export@{
            if (busy) return@export
            showErrors = true
            error = null
            // Everything from the current state, not this composition's copies: an edit and a tap can both land
            // before the screen recomposes.
            val start = parseDate(from)
            val end = parseDate(to)
            val current = trip ?: return@export
            if (start == null || end == null || end < start || tripRange != start to end) return@export
            val chosenTemplate = templates[selected]
            val typed = rates.map { Rate.parse(it.text) }
            if (neededRates(chosenTemplate, current.rows).any { typed[PAIRS.indexOf(it)] == null }) return@export
            val chosen = Rates(PAIRS.indices.mapNotNull { i -> typed[i]?.let { PAIRS[i] to it } }.toMap())
            // The old files are about to be deleted and rewritten: Share must not offer them meanwhile.
            done = null
            busy = true
            val inputs = ExportInputs(from, to, chosenTemplate, rates.map { it.text })
            scope.launch {
                try {
                    val result =
                        withContext(Dispatchers.IO) {
                            writeExport(
                                context,
                                current,
                                chosenTemplate,
                                chosen,
                                start,
                                end,
                            ) { attachments.read(it) }
                        }
                    // Edited while it ran: the files match fields no longer shown, so drop them.
                    if (inputs != ExportInputs(from, to, templates[selected], rates.map { it.text })) {
                        return@launch
                    }
                    prefs
                        .edit()
                        .putString("from", inputs.from)
                        .putString("to", inputs.to)
                        .putString("template", inputs.template.name)
                        .apply {
                            PAIRS.forEachIndexed {
                                i,
                                (a, b),
                                ->
                                typed[i]?.let { putString("rate_${a}_$b", it.toString()) }
                            }
                        }.apply()
                    done = result
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = "Export failed: ${e::class.simpleName}. Nothing was shared."
                } finally {
                    busy = false
                }
            }
        },
        onShare = { done?.second?.let(onShare) },
        onBack = onClose,
    )
}

/** What an export was made from, to tell whether the fields changed while it ran. */
private data class ExportInputs(
    val from: String,
    val to: String,
    val template: Template,
    val rates: List<String>,
)

private const val NOT_SET = "Not set: get the ECB rate or type it"
private const val LAST_USED = "Last rate used"
private const val TYPED = "Typed by you"

/** Writes the CSV and, when there are receipts, the zip into a fresh cache folder (shared through FileProvider). */
private suspend fun writeExport(
    context: Context,
    trip: Trip,
    template: Template,
    rates: Rates,
    from: LocalDate,
    to: LocalDate,
    read: suspend (AttachmentId) -> ByteArray?,
): Pair<ExportDone, List<File>> {
    // A new sub-folder each time: an app still holding the read grant of an earlier share cannot open this export
    // under the same URI. The earlier folders go first, so only one export is ever on disk.
    val root = File(context.cacheDir, EXPORT_DIR).apply { deleteRecursively() }
    val dir = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
    val csvFile = File(dir, "trip_${from}_$to.csv")
    csvFile.writeText(csv(template, trip.rows, rates))
    val files = receiptNames(template, trip.attachments)
    if (files.isEmpty()) return ExportDone(csvFile.name, trip.rows.size, null, 0, 0, 0) to listOf(csvFile)
    val zipFile = File(dir, "receipts_${from}_$to.zip")
    val report = zipFile.outputStream().buffered().use { writeReceiptZip(files, read, it) }
    return ExportDone(csvFile.name, trip.rows.size, zipFile.name, report.files, zipFile.length(), report.unreadable) to
        listOf(csvFile, zipFile)
}

/** The cache sub-folder the app's FileProvider exposes for sharing (see androidApp `file_paths.xml`). */
const val EXPORT_DIR = "trip-export"

/**
 * Deletes the last export's decrypted CSV and receipts. Called at app start: by then any share has finished, and the
 * plain copies must not outlive the session that made them (the store keeps receipts encrypted, ADR 0040).
 */
fun clearTripExportFiles(context: Context) {
    File(context.cacheDir, EXPORT_DIR).deleteRecursively()
    clearedInProcess.set(true)
}

/**
 * [clearTripExportFiles] unless this process already ran it. An activity restored after process death has a saved
 * state yet belongs to a new process, so the files of the old one must still go.
 */
fun clearTripExportFilesOncePerProcess(context: Context) {
    if (!clearedInProcess.get()) clearTripExportFiles(context)
}

private val clearedInProcess = AtomicBoolean(false)

private fun fetchEcb(): EcbRate? {
    val connection = URL(ECB_DAILY_URL).openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 10_000
    return try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
        // The file is about 2 KB; read at most 64 KB so a captive portal cannot fill memory.
        val bytes = connection.inputStream.use { it.readNBytesCompat(64 * 1024) }
        parseEcbDaily(bytes.decodeToString())
    } finally {
        connection.disconnect()
    }
}

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

/** The shipped template plus the ones the user added, stored as files in the app's private storage. */
private class TemplateFiles(
    private val context: Context,
) {
    private val dir get() = File(context.filesDir, "trip-templates")

    fun all(): List<Template> {
        // Only *.json: a .tmp left by a crash mid-save is never listed.
        val added =
            dir
                .listFiles { f -> f.name.endsWith(".json") }
                .orEmpty()
                .sortedBy { it.name }
                .mapNotNull { runCatching { Templates.parse(it.readText()) }.getOrNull() }
        return listOf(Templates.EXPENSE_CLAIM) +
            added.filter { !Templates.sameName(it.name, Templates.EXPENSE_CLAIM.name) }
    }

    /** Reads and checks [uri], then keeps a copy; a template with the same name replaces the older one. */
    fun add(uri: Uri): Template {
        val bytes =
            context.contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(MAX_TEMPLATE + 1) }
                ?: throw TemplateException("The file could not be read")
        if (bytes.size > MAX_TEMPLATE) throw TemplateException("Not a trip export template: the file is too large")
        val template = Templates.parse(bytes.decodeToString())
        if (Templates.sameName(template.name, Templates.EXPENSE_CLAIM.name)) {
            throw TemplateException("A template called \"${template.name}\" ships with the app: rename yours")
        }
        // One file per template name, so adding it again replaces it; written aside first so a failure keeps the old.
        dir.mkdirs()
        // The file of a template with the same normalised name is replaced ("Acme " replaces "acme"); any other name
        // gets a new file, so two names can never share one by a slug or hash collision.
        val file =
            dir
                .listFiles { f -> f.name.endsWith(".json") }
                .orEmpty()
                .firstOrNull { f ->
                    runCatching { Templates.sameName(Templates.parse(f.readText()).name, template.name) }
                        .getOrDefault(false)
                } ?: File(dir, "${slug(Templates.nameKey(template.name))}-${UUID.randomUUID()}.json")
        val tmp = File(dir, file.name + ".tmp")
        tmp.writeText(Templates.encode(template))
        if (!tmp.renameTo(file)) throw TemplateException("The template could not be saved")
        return template
    }

    companion object {
        const val MAX_TEMPLATE = 64 * 1024
    }
}
