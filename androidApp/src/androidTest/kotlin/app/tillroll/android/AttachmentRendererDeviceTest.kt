package app.tillroll.android

import android.graphics.Color
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

/** PDF pages through the platform's `PdfRenderer`, which Robolectric does not have (ADR 0190). */
@RunWith(AndroidJUnit4::class)
class AttachmentRendererDeviceTest {
    private val scratch =
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "renderer-test").apply {
            deleteRecursively()
            mkdirs()
        }
    private val renderer = AttachmentRenderer(scratch)

    private fun pdf(vararg colors: Int): ByteArray {
        val document = PdfDocument()
        colors.forEachIndexed { i, color ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(200, 400, i + 1).create())
            // The bottom half stays unpainted: it must come out white, not transparent.
            page.canvas.clipRect(0, 0, 200, 200)
            page.canvas.drawColor(color)
            document.finishPage(page)
        }
        return ByteArrayOutputStream()
            .also {
                document.writeTo(it)
                document.close()
            }.toByteArray()
    }

    @Test
    fun drawsEachPageWithinTheBudgetAndLeavesNoFile() =
        runBlocking {
            val bytes = pdf(Color.RED, Color.BLUE)
            for ((index, color) in listOf(Color.RED, Color.BLUE).withIndex()) {
                val page = checkNotNull(renderer.render(bytes, "application/pdf", index, 80_000))
                assertEquals(2, page.pageCount)
                val image = page.image.asAndroidBitmap()
                assertEquals(200 to 400, image.width to image.height)
                assertEquals(color, image.getPixel(100, 100))
                assertEquals(Color.WHITE, image.getPixel(100, 300))
            }
            assertTrue(scratch.list().orEmpty().isEmpty(), "a decrypted copy stayed on disk")
        }

    @Test
    fun aDamagedPdfFailsAndLeavesNoFile() {
        assertFails { runBlocking { renderer.render("not a pdf".encodeToByteArray(), "application/pdf", 0, 80_000) } }
        assertTrue(scratch.list().orEmpty().isEmpty(), "a decrypted copy stayed on disk")
    }
}
