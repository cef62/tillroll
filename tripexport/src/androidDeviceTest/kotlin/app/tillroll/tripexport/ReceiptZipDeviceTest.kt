package app.tillroll.tripexport

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.ExpenseId
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.time.measureTime

/** Receipt shrinking on the real Bitmap codecs: the plan's gate of under 400 KB a receipt on average (ADR 0170). */
@RunWith(AndroidJUnit4::class)
class ReceiptZipDeviceTest {
    /**
     * A 12 MP phone photo of a receipt: off-white paper on a darker table, lines of text, and sensor-like noise.
     * Noise is what makes JPEGs heavy, so this is harder to shrink than a clean scan.
     */
    private fun photo(
        seed: Int,
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
        width: Int = 4032,
        height: Int = 3024,
    ): ByteArray {
        val random = Random(seed)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(90, 70, 50))
        val paper = Paint().apply { color = Color.rgb(245, 243, 236) }
        canvas.drawRect(width * 0.3f, height * 0.05f, width * 0.7f, height * 0.95f, paper)
        val ink =
            Paint().apply {
                color = Color.rgb(40, 40, 40)
                textSize = height / 60f
                isAntiAlias = true
            }
        var y = height * 0.1f
        while (y < height * 0.9f) {
            canvas.drawText(
                "ITEM ${random.nextInt(1000)}  ....  ${random.nextInt(100)}.${random.nextInt(10, 99)}",
                width * 0.33f,
                y,
                ink,
            )
            y += ink.textSize * 1.6f
        }
        val pixels = IntArray(width)
        for (row in 0 until height) {
            bitmap.getPixels(pixels, 0, width, 0, row, width, 1)
            for (i in pixels.indices) {
                val n = random.nextInt(-10, 11)
                val p = pixels[i]
                pixels[i] =
                    Color.rgb(
                        (Color.red(p) + n).coerceIn(0, 255),
                        (Color.green(p) + n).coerceIn(0, 255),
                        (
                            Color.blue(p) +
                                n
                        ).coerceIn(0, 255),
                    )
            }
            bitmap.setPixels(pixels, 0, width, 0, row, width, 1)
        }
        return ByteArrayOutputStream().also { bitmap.compress(format, 92, it) }.toByteArray()
    }

    private fun bounds(bytes: ByteArray) =
        BitmapFactory
            .Options()
            .apply {
                inJustDecodeBounds = true
            }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }

    @Test
    fun photosShrinkToUnder400KbOnAverageAt1600Px(): Unit =
        runBlocking {
            val photos = (1..5).map { photo(it) }
            var shrunk: List<ByteArray>
            val time = measureTime { shrunk = photos.map { requireNotNull(shrink(it)) } }
            shrunk.forEach {
                val b = bounds(it)
                assertEquals("image/jpeg", b.outMimeType)
                assertEquals(1600, maxOf(b.outWidth, b.outHeight))
                assertEquals(1200, minOf(b.outWidth, b.outHeight))
            }
            val average = shrunk.sumOf { it.size } / shrunk.size
            Log.i(
                "TripExportPerf",
                "5 photos of ${photos.sumOf { it.size } / 5 / 1000} KB shrunk to $average B average in $time",
            )
            assertTrue(average < 400_000, "average $average B")
        }

    @Test
    fun aLongReceiptKeepsItsWidth(): Unit =
        runBlocking {
            // 1000 x 5000: a long-side cap of 1600 would leave it 320 px wide and unreadable; the budget keeps ~620.
            val b = bounds(requireNotNull(shrink(photo(11, width = 1000, height = 5000))))
            assertTrue(b.outWidth in 600..640 && b.outHeight in 3000..3200, "${b.outWidth}x${b.outHeight}")
        }

    @Test
    fun exifRotationIsApplied(): Unit =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val file = File(context.cacheDir, "rotated.jpg").apply { writeBytes(photo(7, width = 2000, height = 1000)) }
            ExifInterface(file.path).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            val b = bounds(requireNotNull(shrink(file.readBytes())))
            // 2000 x 1000 is 2 MP, over the 1.92 MP budget: scaled by sqrt(0.96) to 1960 x 980, then turned upright.
            assertEquals(1960 to 980, b.outHeight to b.outWidth)
        }

    @Test
    fun mirroredExifOrientationsAreApplied(): Unit =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            // 200 x 100 white with a red top-left corner; each orientation moves the corner to a known place.
            val source =
                Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply {
                    Canvas(this).apply {
                        drawColor(Color.WHITE)
                        drawRect(0f, 0f, 50f, 25f, Paint().apply { color = Color.RED })
                    }
                }
            val jpeg =
                ByteArrayOutputStream()
                    .also {
                        source.compress(
                            Bitmap.CompressFormat.JPEG,
                            95,
                            it,
                        )
                    }.toByteArray()
            val cases =
                mapOf(
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL to Triple(200, 190, 5),
                    ExifInterface.ORIENTATION_FLIP_VERTICAL to Triple(200, 5, 90),
                    ExifInterface.ORIENTATION_TRANSPOSE to Triple(100, 5, 10),
                    ExifInterface.ORIENTATION_TRANSVERSE to Triple(100, 90, 190),
                )
            cases.forEach { (tag, expected) ->
                val (width, x, y) = expected
                val file = File(context.cacheDir, "mirrored.jpg").apply { writeBytes(jpeg) }
                ExifInterface(file.path).apply {
                    setAttribute(ExifInterface.TAG_ORIENTATION, tag.toString())
                    saveAttributes()
                }
                val shrunk = requireNotNull(shrink(file.readBytes()))
                val out = BitmapFactory.decodeByteArray(shrunk, 0, shrunk.size)
                assertEquals(width, out.width, "orientation $tag")
                val p = out.getPixel(x, y)
                assertTrue(Color.red(p) > 200 && Color.green(p) < 80, "orientation $tag: no red at $x,$y")
            }
        }

    @Test
    fun locationInExifNeverReachesTheZip(): Unit =
        runBlocking {
            // A small JPEG that re-encoding would not shrink must still lose its EXIF (GPS from the gallery).
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val file = File(context.cacheDir, "gps.jpg").apply { writeBytes(photo(9, width = 400, height = 300)) }
            ExifInterface(file.path).apply {
                setAttribute(ExifInterface.TAG_GPS_LATITUDE, "36/1,6/1,0/1")
                setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
                saveAttributes()
            }
            val shrunk = requireNotNull(shrink(file.readBytes()))
            assertNull(ExifInterface(ByteArrayInputStream(shrunk)).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        }

    @Test
    fun transparentPngBecomesJpegAndJunkDoesNotDecode() {
        val png =
            ByteArrayOutputStream()
                .also {
                    Bitmap
                        .createBitmap(
                            300,
                            200,
                            Bitmap.Config.ARGB_8888,
                        ).compress(Bitmap.CompressFormat.PNG, 100, it)
                }.toByteArray()
        val jpeg = requireNotNull(shrink(png))
        val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
        assertEquals("image/jpeg", bounds(jpeg).outMimeType)
        // Transparent pixels land on white, not black.
        assertTrue(Color.red(decoded.getPixel(10, 10)) > 240)
        assertNull(shrink(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun zipHoldsShrunkPhotosAndPdfsAndSkipsUnreadable(): Unit =
        runBlocking {
            fun attachment(
                id: String,
                mime: String,
            ) = Attachment(
                AttachmentId(id),
                ExpenseId("e"),
                AttachmentKind.RECEIPT,
                mime,
                1,
                "0".repeat(64),
                Instant.fromEpochMilliseconds(1_800_000_000_000),
            )
            val pdf = "%PDF-1.4 test".encodeToByteArray()
            val store = mapOf("photo" to photo(3), "pdf" to pdf, "junk" to byteArrayOf(9, 9), "fakepdf" to photo(4))
            val files =
                listOf(
                    ReceiptFile(attachment("photo", "image/jpeg"), "2026-03-05_food"),
                    ReceiptFile(attachment("pdf", "application/pdf"), "2026-03-05_food"),
                    ReceiptFile(attachment("junk", "image/png"), "2026-03-06_taxi"),
                    ReceiptFile(attachment("gone", "image/jpeg"), "2026-03-07_hotel"),
                    // A photo stored as a PDF is never copied raw: its EXIF would go with it.
                    ReceiptFile(attachment("fakepdf", "application/pdf"), "2026-03-08_food"),
                )
            val out = ByteArrayOutputStream()
            val report = writeReceiptZip(files, { store[it.value] }, out)
            assertEquals(ZipReport(files = 2, unreadable = 3), report)
            val entries = mutableMapOf<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
                while (true) entries[(zip.nextEntry ?: break).name] = zip.readBytes()
            }
            assertEquals(setOf("2026-03-05_food.jpg", "2026-03-05_food.pdf"), entries.keys)
            assertEquals(
                1600,
                maxOf(
                    bounds(entries.getValue("2026-03-05_food.jpg")).outWidth,
                    bounds(entries.getValue("2026-03-05_food.jpg")).outHeight,
                ),
            )
            assertTrue(pdf.contentEquals(entries.getValue("2026-03-05_food.pdf")))
        }
}
