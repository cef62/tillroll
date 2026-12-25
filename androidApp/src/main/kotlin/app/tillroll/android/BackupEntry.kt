package app.tillroll.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import app.tillroll.backup.Backup
import app.tillroll.backup.BackupFolder
import app.tillroll.backup.Restored
import app.tillroll.backup.TreeFolder
import app.tillroll.backup.restorePending
import app.tillroll.security.AndroidAppLock
import app.tillroll.shared.ui.screens.BackupResult
import app.tillroll.shared.ui.screens.BackupScreen
import app.tillroll.shared.ui.screens.BackupUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * Settings → Backup (ADR 0120, 0150): the folder picked with the system picker, export to it, and erase and restore
 * from it. Work runs in [AppData.scope], so leaving the screen does not stop an export or a restore half way, and the
 * outcome waits here for the user's return.
 */
object Backups {
    private const val PREFS = "backup"
    private const val FOLDER = "folder"

    /** Folder name, busy flag and last outcome; the store fields are filled in when the screen draws. */
    val progress = MutableStateFlow(BackupUi())

    /**
     * A named folder that replaces the picked one, for the device test that drives export and restore from Settings:
     * an instrumented test cannot drive the system picker.
     */
    @VisibleForTesting
    internal var testFolder: Pair<String, BackupFolder>? = null

    private fun openFolder(app: Context): BackupFolder? =
        testFolder?.second ?: folder(app)?.let { TreeFolder(app.contentResolver, it) }

    /** The picked folder, while the app still holds access to it (the user can revoke it in system settings). */
    fun folder(context: Context): Uri? {
        val saved = prefs(context).getString(FOLDER, null)?.let(Uri::parse) ?: return null
        return saved.takeIf { uri ->
            context.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission && it.isWritePermission
            }
        }
    }

    fun setFolder(
        context: Context,
        tree: Uri,
    ) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val resolver = context.contentResolver
        val old = folder(context)?.takeIf { it != tree }
        // Take and save the new folder before releasing the old one: a failed pick keeps the working folder.
        resolver.takePersistableUriPermission(tree, flags)
        check(prefs(context).edit().putString(FOLDER, tree.toString()).commit()) { "backup folder not saved" }
        old?.let { runCatching { resolver.releasePersistableUriPermission(it, flags) } }
    }

    /** The folder's name as the provider shows it, e.g. "Tillroll"; the URI's last segment if it will not say. */
    fun folderName(
        context: Context,
        tree: Uri,
    ): String =
        runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            context.contentResolver
                .query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: tree.lastPathSegment.orEmpty()

    /** Reads the folder's name and the restore marker off the main thread (a cloud provider can be slow). */
    suspend fun refresh(context: Context) {
        val app = context.applicationContext
        val (name, pending) =
            withContext(Dispatchers.IO) {
                (testFolder?.first ?: folder(app)?.let { folderName(app, it) }) to restorePending(app)
            }
        progress.update { it.copy(folder = name, restorePending = pending) }
    }

    fun pick(
        context: Context,
        tree: Uri,
    ) {
        // A job like the others: no export or restore runs while the folder changes, a failure is shown, and the
        // actions come back only once the screen names the new folder.
        launchJob(context.applicationContext, BackupUi.Busy.PICKING) {
            setFolder(context.applicationContext, tree)
            null
        }
    }

    fun export(context: Context) {
        val app = context.applicationContext
        launchJob(app, BackupUi.Busy.EXPORTING) {
            val target = openFolder(app) ?: return@launchJob BackupResult.Failed(NO_FOLDER)
            val opened = AppData.open(app) as? StoreState.Ready ?: return@launchJob BackupResult.Failed(NOT_OPEN)
            val report = Backup(opened.store.data).export(target)
            BackupResult.Exported(report.expenses, report.problems.map { it.path })
        }
    }

    fun restore(context: Context) {
        val app = context.applicationContext
        launchJob(app, BackupUi.Busy.RESTORING) {
            val source = openFolder(app) ?: return@launchJob BackupResult.Failed(NO_FOLDER)
            when (val r = AppData.restore(app, source)) {
                is Restored.Done -> {
                    val report = r.report
                    val count =
                        report.expensesAdded + report.expensesUpdated + report.expensesUnchanged +
                            report.expensesKeptNewer
                    BackupResult.Restored(count, report.problems.map { it.path })
                }

                is Restored.NothingToRestore -> {
                    BackupResult.NothingToRestore(r.problems.map { it.path })
                }

                is Restored.Failed -> {
                    BackupResult.Failed(r.reason)
                }
            }
        }
    }

    // One job at a time: the screen offers no action while busy, and this check covers a double tap.
    private fun launchJob(
        app: Context,
        busy: BackupUi.Busy,
        work: suspend () -> BackupResult?,
    ) {
        var started = false
        progress.update {
            if (it.busy != null) return@update it
            started = true
            it.copy(busy = busy, result = null)
        }
        if (!started) return
        AppData.scope.launch {
            var result: BackupResult? = BackupResult.Failed(CANCELLED)
            try {
                result =
                    try {
                        withContext(Dispatchers.IO) { work() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // A provider error (folder deleted, cloud offline) or a full disk: say so, keep running.
                        Log.w("Tillroll", "backup failed", e)
                        BackupResult.Failed(e.message ?: e.toString())
                    }
            } finally {
                // Folder name first: the actions come back only once the screen names the folder they will use.
                withContext(NonCancellable) { refresh(app) }
                progress.update { it.copy(busy = null, result = result) }
            }
        }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val NOT_OPEN = "your data is not open"
    private const val NO_FOLDER = "no backup folder, or Tillroll lost access to it. Pick it again"
    private const val CANCELLED = "stopped before it finished"
}

/** The Backup screen on the real folder and store. */
@Composable
fun BackupEntry(onClose: () -> Unit) {
    val context = LocalContext.current
    val progress by Backups.progress.collectAsState()
    val store by AppData.state.collectAsState()
    val pick =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
            tree?.let { Backups.pick(context, it) }
        }
    LaunchedEffect(Unit) {
        Backups.refresh(context)
        AppData.open(context)
    }
    BackupScreen(
        state =
            progress.copy(
                canExport = store is StoreState.Ready,
                keyLost = store is StoreState.KeyLost,
            ),
        onPickFolder = {
            // The picker returns a result: one longer stay away does not lock the app (ADR 0111).
            AndroidAppLock.get(context).allowExternalActivity()
            pick.launch(null)
        },
        onExport = { Backups.export(context) },
        onRestore = { Backups.restore(context) },
        onBack = onClose,
    )
}
