package app.tillroll.android

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.asImageBitmap
import app.tillroll.shared.ui.components.PreviewPage
import app.tillroll.shared.ui.components.PreviewRenderer
import app.tillroll.tripexport.decodeUpright
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Draws photos and PDFs inside the app, so no other app gets the file and no readable copy of it stays on disk
 * (ADR 0190). [scratch] is a folder in the app's private storage.
 */
class AttachmentRenderer(
    private val scratch: File,
) : PreviewRenderer {
    override suspend fun render(
        bytes: ByteArray,
        mimeType: String,
        page: Int,
        maxPixels: Int,
    ): PreviewPage? =
        withContext(Dispatchers.IO) {
            if (mimeType == "application/pdf") {
                pdfPage(bytes, page, maxPixels)
            } else {
                decodeUpright(bytes, maxPixels)?.let { PreviewPage(it.asImageBitmap(), 1) }
            }
        }

    /** Throws for a damaged or password-protected PDF. */
    private fun pdfPage(
        bytes: ByteArray,
        index: Int,
        maxPixels: Int,
    ): PreviewPage =
        openPdf(unnamedFile(bytes)).use { pdf ->
            pdf.openPage(index).use { page ->
                // Page sizes are in points (1/72 inch): scaled up to the budget, or down for a poster.
                val scale = sqrt(maxPixels.toDouble() / (page.width.toLong() * page.height))
                val bitmap =
                    Bitmap.createBitmap(
                        (page.width * scale).roundToInt().coerceIn(1, maxPixels),
                        (page.height * scale).roundToInt().coerceIn(1, maxPixels),
                        Bitmap.Config.ARGB_8888,
                    )
                // PDF pages have no background of their own.
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                PreviewPage(bitmap.asImageBitmap(), pdf.pageCount)
            }
        }

    private fun openPdf(file: ParcelFileDescriptor) =
        try {
            PdfRenderer(file)
        } catch (e: Throwable) {
            // Before Android 15 a refused PDF stays open until garbage collection. Closing twice is harmless.
            file.close()
            throw e
        }

    /**
     * `PdfRenderer` reads only from a file. This one is deleted before anything is written to it: the open
     * descriptor still works, and the system frees the content when it closes, also if the app is killed.
     */
    private fun unnamedFile(bytes: ByteArray): ParcelFileDescriptor {
        val file = File.createTempFile("preview", null, scratch)
        val descriptor =
            try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE)
            } catch (e: Throwable) {
                file.delete()
                throw e
            }
        try {
            // Still named: write nothing, rather than a readable copy that stays.
            check(file.delete()) { "scratch file not deleted" }
            // Not closed: closing the stream would close the descriptor PdfRenderer is about to use.
            FileOutputStream(descriptor.fileDescriptor).write(bytes)
        } catch (e: Throwable) {
            descriptor.close()
            throw e
        }
        return descriptor
    }
}
