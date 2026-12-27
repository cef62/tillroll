package app.tillroll.tripexport

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import app.tillroll.shared.domain.AttachmentId
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class ZipReport(
    val files: Int,
    /** Attachments that could not be read from the store or images that do not decode; left out, never fatal. */
    val unreadable: Int,
)

/**
 * Pixel budget and JPEG quality of shrunk receipts (ADR 0170): 1600 x 1200 for a 4:3 photo. A budget, not a long
 * side, so a long till receipt keeps its width and stays readable.
 */
const val MAX_PIXELS = 1600 * 1200
const val QUALITY = 70

/**
 * Writes [files] to [out] as a zip, one attachment in memory at a time. Images are shrunk with [shrink]; PDFs go
 * in as stored. An image that does not decode is left out and counted, never copied raw (its metadata would leak).
 */
suspend fun writeReceiptZip(
    files: List<ReceiptFile>,
    read: suspend (AttachmentId) -> ByteArray?,
    out: OutputStream,
): ZipReport {
    var written = 0
    var unreadable = 0
    ZipOutputStream(out).use { zip ->
        for (file in files) {
            val bytes =
                try {
                    read(file.attachment.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            if (bytes == null) {
                unreadable++
                continue
            }
            // Only images are rebuilt; anything else goes in as is, so it must really be a PDF: a photo stored with
            // the wrong type would otherwise carry its EXIF (GPS location) into the zip.
            val content = if (file.isImage) shrink(bytes) else bytes.takeIf { it.startsWith(PDF_MAGIC) }
            if (content == null) {
                unreadable++
                continue
            }
            val name = file.name + "." + if (file.isImage) "jpg" else file.attachment.extension
            zip.putNextEntry(ZipEntry(name).apply { time = file.attachment.addedAt.toEpochMilliseconds() })
            zip.write(content)
            zip.closeEntry()
            written++
        }
    }
    return ZipReport(written, unreadable)
}

private val PDF_MAGIC = "%PDF-".encodeToByteArray()

private fun ByteArray.startsWith(prefix: ByteArray) =
    size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

/**
 * [bytes] as a JPEG of at most [MAX_PIXELS] pixels, at [QUALITY], upright per its EXIF orientation and on
 * white where it was transparent. Null if it does not decode. Always re-encoded, even when that is larger: the
 * original's EXIF (GPS location, device) must never reach the zip.
 */
fun shrink(bytes: ByteArray): ByteArray? {
    val image = decodeUpright(bytes, MAX_PIXELS) ?: return null
    val out = ByteArrayOutputStream()
    // A size JPEG cannot hold (over 65535 px a side) fails to encode: counted as unreadable, never an empty file.
    if (!image.compress(Bitmap.CompressFormat.JPEG, QUALITY, out) || out.size() == 0) return null
    return out.toByteArray()
}

/**
 * The image in [bytes] in at most [maxPixels] pixels, upright per its EXIF orientation and on white where it was
 * transparent. Null if it does not decode. Also draws the app's attachment previews (ADR 0190).
 */
fun decodeUpright(
    bytes: ByteArray,
    maxPixels: Int,
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    // Decode at a power-of-two reduction that stays at or above the budget, then scale the rest smoothly.
    var sample = 1
    while (bounds.outWidth.toLong() / (sample * 2) * (bounds.outHeight / (sample * 2)) >= maxPixels) sample *= 2
    val decoded =
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
    val scale = minOf(1.0, sqrt(maxPixels.toDouble() / (decoded.width.toLong() * decoded.height)))
    // Whole-pixel target sizes, so a 4:3 photo lands on exactly 1600 x 1200.
    val scaled =
        if (scale < 1.0) {
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).roundToInt().coerceAtLeast(1),
                (decoded.height * scale).roundToInt().coerceAtLeast(1),
                true,
            )
        } else {
            decoded
        }
    val transformed =
        orientation(bytes)?.let {
            Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, it, true)
        } ?: scaled
    if (!transformed.hasAlpha()) return transformed
    return Bitmap.createBitmap(transformed.width, transformed.height, Bitmap.Config.ARGB_8888).also {
        Canvas(it).apply {
            drawColor(Color.WHITE)
            drawBitmap(transformed, 0f, 0f, null)
        }
    }
}

/** The EXIF orientation as a matrix: re-encoding drops the tag, so all eight cases are applied to the pixels. */
private fun orientation(bytes: ByteArray): Matrix? =
    runCatching {
        val tag =
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        val (degrees, mirror) =
            when (tag) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0f to true
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f to false
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180f to true
                ExifInterface.ORIENTATION_TRANSPOSE -> 90f to true
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f to false
                ExifInterface.ORIENTATION_TRANSVERSE -> -90f to true
                ExifInterface.ORIENTATION_ROTATE_270 -> -90f to false
                else -> return@runCatching null
            }
        Matrix().apply {
            setRotate(degrees)
            if (mirror) postScale(-1f, 1f)
        }
    }.getOrNull()
