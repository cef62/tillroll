package app.tillroll.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.tillroll.scan.rememberPhotoScanner
import app.tillroll.security.AndroidAppLock
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.expense.NewAttachment
import app.tillroll.shared.ui.expense.ExpenseEditor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/**
 * The shared expense form (ADR 0160) on the real store: add ([expenseId] null), edit, or confirm a draft. A receipt
 * is taken with the document scanner (camera or gallery); an invoice or other proof is picked as a photo or PDF.
 * Both open another activity, so each calls the app lock's allowance first (ADR 0111). Saves go through
 * [Store.expenses], so they raise budget alerts (ADR 0150).
 */
@Composable
fun ExpenseFormEntry(
    expenseId: String?,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val allowance = { AndroidAppLock.get(context).allowExternalActivity() }
    val photo = rememberPhotoScanner(allowance)
    val file = rememberFilePicker(allowance)
    WithStore(if (expenseId == null) "Add expense" else "Expense", onClose) { store ->
        ExpenseEditor(
            expenseId = expenseId?.let(::ExpenseId),
            expenses = store.expenses,
            attachments = store.attachments,
            categories = store.categories,
            accounts = store.accounts,
            suggest = store::suggestCategory,
            pickProof = { kind ->
                if (kind == AttachmentKind.RECEIPT) {
                    photo()?.let { NewAttachment(it, "image/jpeg", sha256(it), kind) }
                } else {
                    file()?.let { read(context, it, kind) }
                }
            },
            previews = remember { AttachmentRenderer(context.cacheDir) },
            onDone = onClose,
        )
    }
}

/** The system file picker for a photo or PDF; null when cancelled. */
@Composable
private fun rememberFilePicker(onLaunch: () -> Unit): suspend () -> Uri? {
    val pending = remember { arrayOfNulls<CompletableDeferred<Uri?>>(1) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> pending[0]?.complete(uri) }
    return remember(launcher) {
        val pick: suspend () -> Uri? = {
            val result = CompletableDeferred<Uri?>().also { pending[0] = it }
            onLaunch()
            launcher.launch(arrayOf("image/*", "application/pdf"))
            result.await().also { pending[0] = null }
        }
        pick
    }
}

/**
 * Reads a picked file. JPEG, PNG and PDF are kept as they are; another image type (HEIC from the camera, WebP) is
 * converted to JPEG, the attachment store's types (ADR 0051). Refuses files over [MAX_BYTES].
 */
private suspend fun read(
    context: Context,
    uri: Uri,
    kind: AttachmentKind,
): NewAttachment =
    withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val type = resolver.getType(uri) ?: error("unknown file type")
        val bytes =
            checkNotNull(resolver.openInputStream(uri)) { "file not readable" }.use { input ->
                // Bounded read (InputStream.readNBytes needs Android 13): stop as soon as the file is too large.
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(BUFFER)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    check(out.size() <= MAX_BYTES) { "file too large" }
                }
                out.toByteArray()
            }
        val (data, mime) =
            if (type in Attachment.EXTENSIONS) {
                bytes to type
            } else {
                check(type.startsWith("image/")) { "unsupported type $type" }
                // Bounds first: a small, highly compressed file can still decode to a gigabyte of pixels.
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                check(bounds.outWidth > 0 && bounds.outHeight > 0) { "image not readable" }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                val bitmap =
                    checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)) { "image not readable" }
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                bitmap.recycle()
                out.toByteArray() to "image/jpeg"
            }
        NewAttachment(data, mime, sha256(data), kind)
    }

private fun sha256(bytes: ByteArray) =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private const val MAX_BYTES = NewAttachment.MAX_BYTES
private const val JPEG_QUALITY = 90

// Longest side kept for a converted photo: legible for any receipt, at most ~64 MB while converting.
private const val MAX_SIDE = 4096
private const val BUFFER = 64 * 1024
