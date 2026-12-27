package app.tillroll.android.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.unit.dp
import app.tillroll.android.AttachmentRenderer
import app.tillroll.android.scan.ToggleLock
import app.tillroll.shared.App
import app.tillroll.shared.ui.AppSlots
import app.tillroll.shared.ui.components.AttachmentItem
import app.tillroll.shared.ui.components.AttachmentViewer
import app.tillroll.shared.ui.components.LoadPreview
import app.tillroll.shared.ui.components.PreviewPage
import app.tillroll.shared.ui.lock.LockState
import app.tillroll.shared.ui.theme.TillrollTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

/** An invented receipt: a grey header over lines on white. */
fun demoPreview(pages: Int = 1): PreviewPage {
    val image = ImageBitmap(300, 600)
    val canvas = Canvas(image)

    fun bar(
        top: Float,
        height: Float,
        color: Color,
        right: Float = 270f,
    ) = canvas.drawRect(30f, top, right, top + height, Paint().apply { this.color = color })
    canvas.drawRect(0f, 0f, 300f, 600f, Paint().apply { color = Color.White })
    bar(30f, 60f, Color.DarkGray)
    for (i in 0..8) bar(130f + i * 45, 14f, Color.Gray, right = if (i % 2 == 0) 270f else 190f)
    return PreviewPage(image, pages)
}

/** Attachment thumbnails and the viewer they open (ADR 0190). PDFs are drawn on a device only. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class AttachmentPreviewTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val inViewer = hasAnyAncestor(isDialog())

    private fun show(load: LoadPreview) =
        compose.setContent { TillrollTheme { Column { AttachmentItem("Invoice · PDF · 12 KB", load) } } }

    @Test
    fun aTapOpensTheFileAndPagesTurn() {
        val asked = mutableListOf<Int>()
        show { page, _ ->
            asked += page
            demoPreview(pages = 2)
        }
        compose.onNodeWithText("Invoice · PDF · 12 KB").performClick()
        compose.onNodeWithText("Page 1 of 2").assertExists()
        compose.onNodeWithText("Previous page").assertDoesNotExist()
        compose.onNodeWithText("Next page").performClick()
        compose.onNodeWithText("Page 2 of 2").assertExists()
        compose.onNodeWithText("Next page").assertDoesNotExist()
        assertEquals("the thumbnail, then each page", listOf(0, 0, 1), asked)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    // Review round 1 (PR 39): the page buttons went away with the page that failed.
    @Test
    fun aPageThatCannotBeDrawnLeavesTheOthersReachable() {
        show { page, _ -> demoPreview(pages = 3).takeIf { page != 1 } }
        compose.onNodeWithText("Invoice · PDF · 12 KB").performClick()
        compose.onNodeWithText("Next page").performClick()
        compose.onNode(hasText("This file cannot be shown", substring = true)).assertExists()
        compose.onNodeWithText("Next page").performClick()
        compose.onNodeWithText("Page 3 of 3").assertExists()
        compose.onNode(hasText("This file cannot be shown", substring = true)).assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun talkBackCanZoomAndTurningThePhoneResetsIt() {
        var width by mutableStateOf(300.dp)
        compose.setContent {
            TillrollTheme {
                Box(Modifier.size(width, 600.dp)) { AttachmentViewer("Receipt", { _, _ -> demoPreview() }) {} }
            }
        }
        val image = compose.onNodeWithContentDescription("Receipt")
        image.performCustomAccessibilityActionWithLabel("Zoom in")
        image.performCustomAccessibilityActionWithLabel("Zoom out")
        image.performCustomAccessibilityActionWithLabel("Zoom in")
        width = 400.dp
        compose.waitForIdle()
        // Offered again only at full view.
        image.performCustomAccessibilityActionWithLabel("Zoom in")
    }

    @Test
    fun viewerLight() = viewer("attachment_viewer_light", dark = false)

    @Test
    fun viewerDark() = viewer("attachment_viewer_dark", dark = true)

    private fun viewer(
        name: String,
        dark: Boolean,
    ) {
        compose.setContent {
            TillrollTheme(darkTheme = dark) {
                AttachmentViewer("Invoice · PDF · 12 KB", { _, _ -> demoPreview(pages = 2) }) {}
            }
        }
        compose.onRoot().captureRoboImage(screenshot(name))
        compose.assertAccessible(minClickables = 2)
    }

    @Test
    fun aFileThatCannotBeReadSaysSo() {
        show { _, _ -> error("damaged") }
        compose.onNodeWithText("Invoice · PDF · 12 KB").performClick()
        compose.onNode(hasText("This file cannot be shown", substring = true) and inViewer).assertExists()
    }

    @Test
    fun theAppLockClosesTheViewer() {
        val lock = ToggleLock()
        compose.setContent {
            App(
                appLock = lock,
                slots = AppSlots(overview = { AttachmentItem("Receipt", { _, _ -> demoPreview() }) }),
            )
        }
        compose.onNodeWithText("Receipt").performClick()
        compose.onNode(isDialog()).assertExists()
        lock.state.value = LockState(enabled = true, locked = true)
        compose.waitForIdle()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("Tillroll is locked").assertExists()
        lock.state.value = LockState(enabled = true)
        compose.waitForIdle()
        compose.onNodeWithText("Receipt").assertExists()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun aPhotoIsDrawnWithinThePixelBudget() =
        runBlocking {
            val photo = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFF0000.toInt()) }
            val png = ByteArrayOutputStream().also { photo.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            val renderer = AttachmentRenderer(File(System.getProperty("java.io.tmpdir")!!))
            val page = checkNotNull(renderer.render(png, "image/png", 0, 20_000))
            assertEquals(1, page.pageCount)
            assertEquals(200 to 100, page.image.width to page.image.height)
            assertEquals(Color.Red, page.image.toPixelMap()[50, 50])
            assertNull(renderer.render(byteArrayOf(1, 2, 3), "image/jpeg", 0, 20_000))
        }
}
