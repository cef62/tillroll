package app.tillroll.android.spike

import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import app.tillroll.shared.receipt.OcrLine
import app.tillroll.shared.receipt.OcrReceipt
import app.tillroll.shared.receipt.ReceiptParser
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Spike 1B (ADR 0020), debug builds only. "Scan receipt" runs the ML Kit document scanner, then text recognition and
 * parser v0, and shows the time from scanned image to parsed result. "OCR photos" runs the same on picked photos
 * (the 0C set). Both write `<name>.ocr.json` to files/ocr (scanned images to files/scans);
 * `scripts/pull-ocr.sh` copies the OCR files off the phone.
 */
class ScanSpikeActivity : ComponentActivity() {
    private val json = Json { prettyPrint = true }
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val outDir by lazy { File(filesDir, "ocr").apply { mkdirs() } }

    // Scanned images go apart from the OCR files, so pull-ocr.sh never drops them into the 0C folder.
    private val scanDir by lazy { File(filesDir, "scans").apply { mkdirs() } }
    private lateinit var log: TextView

    private val scan =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            val uri =
                GmsDocumentScanningResult
                    .fromActivityResultIntent(result.data)
                    ?.pages
                    ?.firstOrNull()
                    ?.imageUri
            // Name scans by time so a new scan never overwrites an older one; keep the image for the 0C set.
            if (result.resultCode == RESULT_OK &&
                uri != null
            ) {
                process(listOf(uri to "scan-${System.currentTimeMillis()}.jpg"), keepImage = true)
            }
        }

    private val pick =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            // Two photos can share a display name (Camera and WhatsApp both have IMG_0001.jpg): number repeats.
            val seen = mutableSetOf<String>()
            val named =
                uris.map { uri ->
                    val name = displayName(uri)
                    val candidates = sequenceOf(name) + generateSequence(1) { it + 1 }.map { "$it-$name" }
                    uri to candidates.first(seen::add)
                }
            process(named, keepImage = false)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        log = TextView(this).apply { setTextIsSelectable(true) }
        val root =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                fitsSystemWindows = true
                setPadding(32, 32, 32, 32)
                addView(Button(context).apply { text = "Scan receipt" }.also { it.setOnClickListener { startScan() } })
                addView(
                    Button(context)
                        .apply {
                            text = "OCR photos"
                        }.also { it.setOnClickListener { pick.launch(arrayOf("image/*")) } },
                )
                addView(ScrollView(context).apply { addView(log) })
            }
        setContentView(root)
        say("Output folder: ${outDir.path}")
    }

    private fun startScan() {
        val options =
            GmsDocumentScannerOptions
                .Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(1)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build()
        GmsDocumentScanning
            .getClient(options)
            .getStartScanIntent(this)
            .addOnSuccessListener { scan.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { say("Scanner unavailable: ${it.message}") }
    }

    /** One image at a time, so timings are not skewed by parallel work. */
    private fun process(
        items: List<Pair<Uri, String>>,
        keepImage: Boolean,
    ) {
        fun next(i: Int) {
            if (i == items.size) return say("Done: ${items.size} image(s)")
            val (uri, name) = items[i]
            // A failed run must not leave an older result looking current.
            File(outDir, "$name.ocr.json").delete()
            // The clock starts before decoding: "scan to result" includes reading the image.
            val start = SystemClock.elapsedRealtime()
            val image =
                runCatching { InputImage.fromFilePath(this, uri) }.getOrElse {
                    say("$name: cannot read image: ${it.message}")
                    return next(i + 1)
                }
            recognizer
                .process(image)
                .addOnSuccessListener { text ->
                    val ocrMs = SystemClock.elapsedRealtime() - start
                    val ocr = text.toOcr(image.width, image.height, ocrMs)
                    val parseStart = SystemClock.elapsedRealtime()
                    val parsed = ReceiptParser.parse(ocr)
                    val parseMs = SystemClock.elapsedRealtime() - parseStart
                    File(
                        outDir,
                        "$name.ocr.json",
                    ).writeText(json.encodeToString(OcrReceipt.serializer(), ocr.copy(parseMs = parseMs)))
                    if (keepImage) {
                        contentResolver.openInputStream(uri)?.use { input ->
                            File(scanDir, name).outputStream().use { input.copyTo(it) }
                        }
                    }
                    say(
                        "$name: ${ocrMs + parseMs} ms | ${parsed.country.value} | total ${parsed.total.value} " +
                            "| date ${parsed.date.value} | shop ${parsed.shop.value}",
                    )
                    next(i + 1)
                }.addOnFailureListener {
                    say("$name: OCR failed: ${it.message}")
                    next(i + 1)
                }
        }
        next(0)
    }

    private fun Text.toOcr(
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

    /** A file name only: a provider's display name like "../x.jpg" must not leave the output folder. */
    private fun displayName(uri: Uri): String =
        (
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment
        )?.substringAfterLast('/')?.takeIf { it.isNotBlank() && it != "." && it != ".." }
            ?: "image-${System.currentTimeMillis()}"

    private fun say(line: String) {
        log.append(line + "\n")
    }
}
