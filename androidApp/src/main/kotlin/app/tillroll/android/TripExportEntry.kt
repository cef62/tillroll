package app.tillroll.android

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import app.tillroll.security.AndroidAppLock
import app.tillroll.tripexport.TripExportRoute
import app.tillroll.tripexport.ui.TripStrings
import java.io.File

/** Trip export (ADR 0170) on the real store; files leave the app only through the share sheet. */
@Composable
fun TripExportEntry(onClose: () -> Unit) {
    val context = LocalContext.current
    WithStore(TripStrings.TITLE, onClose) { s ->
        TripExportRoute(
            s.expenses,
            s.categories,
            s.accounts,
            s.attachments,
            onShare = { share(context, it) },
            onClose = onClose,
            beforePicker = { AndroidAppLock.get(context).allowExternalActivity() },
        )
    }
}

/** Opens the share sheet for [files] (CSV, then zip) with read access granted to the app the user picks. */
private fun share(
    context: Context,
    files: List<File>,
) {
    val authority = "${context.packageName}.files"
    val uris = files.map { FileProvider.getUriForFile(context, authority, it) }
    val send =
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            // The chooser grants read access through ClipData; EXTRA_STREAM alone is not enough on every Android.
            clipData =
                ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    context.startActivity(Intent.createChooser(send, TripStrings.TITLE))
}
