package app.tillroll.scan

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.tillroll.scan.receipt.OcrLine
import app.tillroll.scan.receipt.OcrReceipt
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * ML Kit document scanner (full mode, one page, gallery import allowed) and bundled Latin text recognition, as in
 * spike 1B (ADR 0020). Everything runs on the phone; nothing is uploaded. [onLaunch] runs right before the scanner
 * activity opens: the app lock's allowance for an activity that returns (ADR 0111).
 */
@Composable
fun rememberMlKitScanner(onLaunch: () -> Unit = {}): ReceiptScanner {
    val context = LocalContext.current
    val scanPage = rememberDocumentScanner(onLaunch)
    return remember(context, scanPage) {
        ReceiptScanner {
            scanPage()?.let { uri ->
                try {
                    read(context, uri)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "receipt text recognition failed", e)
                    throw e
                }
            }
        }
    }
}

/**
 * The same document scanner without text recognition: a photo of a receipt or a paper proof as JPEG bytes, or null
 * when the user closes the scanner. [onLaunch] as for [rememberMlKitScanner].
 */
@Composable
fun rememberPhotoScanner(onLaunch: () -> Unit = {}): suspend () -> ByteArray? {
    val context = LocalContext.current
    val scanPage = rememberDocumentScanner(onLaunch)
    return remember(context, scanPage) {
        val scan: suspend () -> ByteArray? = {
            scanPage()?.let { uri ->
                withContext(Dispatchers.IO) {
                    checkNotNull(
                        context.contentResolver.openInputStream(uri),
                    ) { "scan not readable" }.use { it.readBytes() }
                }
            }
        }
        scan
    }
}

/** Opens the scanner for one JPEG page; the page's URI, or null when closed without a scan. */
@Composable
private fun rememberDocumentScanner(onLaunch: () -> Unit): suspend () -> Uri? {
    val context = LocalContext.current
    val pending = remember { arrayOfNulls<CompletableDeferred<ActivityResult>>(1) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            pending[0]?.complete(result)
        }
    return remember(context, launcher) {
        val scan: suspend () -> Uri? = {
            try {
                scanPage(context, launcher, pending, onLaunch)
            } catch (e: CancellationException) {
                // Also a cancelled Play services task (Task.await): the screen then keeps waiting.
                Log.i(TAG, "document scanner: cancelled")
                throw e
            } catch (e: Exception) {
                // The screens show only that the scan failed; the cause goes to logcat for `adb logcat -s Tillroll`.
                Log.w(TAG, "document scanner failed", e)
                throw e
            }
        }
        scan
    }
}

private suspend fun scanPage(
    context: Context,
    launcher: ActivityResultLauncher<IntentSenderRequest>,
    pending: Array<CompletableDeferred<ActivityResult>?>,
    onLaunch: () -> Unit,
): Uri? {
    val activity = context.findActivity()
    val options =
        GmsDocumentScannerOptions
            .Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(1)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
    // One line per step, so a scanner that never opens, hangs or returns at once can be told apart in logcat.
    Log.i(TAG, "document scanner: requesting intent")
    val intent = GmsDocumentScanning.getClient(options).getStartScanIntent(activity).await()
    val result = CompletableDeferred<ActivityResult>().also { pending[0] = it }
    onLaunch()
    Log.i(TAG, "document scanner: launching")
    launcher.launch(IntentSenderRequest.Builder(intent).build())
    val done = result.await()
    pending[0] = null
    Log.i(TAG, "document scanner: result code ${done.resultCode}")
    // A failed launch comes back as RESULT_CANCELED with the SendIntentException in an extra, not as a throw.
    @Suppress("DEPRECATION")
    val launchError =
        done.data?.getSerializableExtra(ActivityResultContracts.StartIntentSenderForResult.EXTRA_SEND_INTENT_EXCEPTION)
    if (launchError is Exception) Log.w(TAG, "document scanner did not launch", launchError)
    return done
        .takeIf { it.resultCode == Activity.RESULT_OK }
        ?.let { GmsDocumentScanningResult.fromActivityResultIntent(it.data) }
        ?.pages
        ?.firstOrNull()
        ?.imageUri
}

private suspend fun read(
    context: Context,
    uri: Uri,
): ScannedReceipt {
    val jpeg =
        withContext(Dispatchers.IO) {
            checkNotNull(context.contentResolver.openInputStream(uri)) { "scan not readable" }.use { it.readBytes() }
        }
    val sha256 = MessageDigest.getInstance("SHA-256").digest(jpeg).joinToString("") { "%02x".format(it) }
    // The clock starts before decoding, as in spike 1B: "scan to result" includes reading the image.
    val start = SystemClock.elapsedRealtime()
    val image = withContext(Dispatchers.IO) { InputImage.fromFilePath(context, uri) }
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    val text = recognizer.use { it.process(image).await() }
    return ScannedReceipt(jpeg, sha256, text.toOcr(image.width, image.height, SystemClock.elapsedRealtime() - start))
}

/** ML Kit's result in the `<image>.ocr.json` format: every line with its box and block index (ADR 0020). */
fun Text.toOcr(
    width: Int,
    height: Int,
    ms: Long,
) = OcrReceipt(
    engine = "mlkit-text-recognition-latin",
    imageWidth = width,
    imageHeight = height,
    ocrMs = ms,
    lines =
        textBlocks.flatMapIndexed { b, block ->
            block.lines.map { line ->
                val r = line.boundingBox ?: Rect()
                OcrLine(line.text, r.left, r.top, r.right, r.bottom, b)
            }
        },
)

private tailrec fun Context.findActivity(): Activity =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> error("the scanner needs an activity")
    }

private suspend fun <T> Task<T>.await(): T =
    suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }

private const val TAG = "Tillroll"
