package app.tillroll.shared.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.tillroll.shared.ui.Strings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/** One drawn page of an attachment. A photo has one page. */
class PreviewPage(
    val image: ImageBitmap,
    val pageCount: Int,
)

/** Draws an attachment from its decrypted bytes; the platform implements it (ADR 0190). */
fun interface PreviewRenderer {
    /** Page [page] (from 0) in about [maxPixels] pixels at most; null when the file cannot be drawn. */
    suspend fun render(
        bytes: ByteArray,
        mimeType: String,
        page: Int,
        maxPixels: Int,
    ): PreviewPage?
}

/** Reads one attachment and draws a page of it, see [PreviewRenderer.render]. */
typealias LoadPreview = suspend (page: Int, maxPixels: Int) -> PreviewPage?

/**
 * An attachment in a list: a thumbnail and [title]; a tap opens it full screen. In a loop, wrap it in `key` with the
 * file's SHA-256: a list that shifts then never shows one file's picture beside another's name, nor draws it again.
 */
@Composable
fun AttachmentItem(
    title: String,
    load: LoadPreview,
    trailing: @Composable (() -> Unit)? = null,
) {
    // Plain remember: the app lock closes the viewer and drops the pictures (ADR 0190).
    var open by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(title) },
        leadingContent = { Thumbnail(load) },
        trailingContent = trailing,
        modifier = Modifier.clickable(onClickLabel = Strings.OPEN_FILE) { open = true },
    )
    if (open) {
        // A dialog, so Back closes it and the screen below keeps its state.
        Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            AttachmentViewer(title, load) { open = false }
        }
    }
}

@Composable
private fun Thumbnail(load: LoadPreview) {
    val preview by produceState<PreviewPage?>(null) { value = load.orNull(0, THUMBNAIL_PIXELS) }
    Box(
        Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        // No descriptions: the row's title already names the file.
        when (val image = preview?.image) {
            null -> {
                Icon(TillrollIcons.Expenses, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // The top of a receipt has the shop's name.
            else -> {
                Image(
                    image,
                    null,
                    Modifier.fillMaxSize(),
                    alignment = Alignment.TopCenter,
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}

/** What the viewer shows for a page: still loading (no value yet), or loaded, with null for a file it cannot draw. */
private class Loaded(
    val page: PreviewPage?,
)

/** A photo or PDF, full screen, one page at a time; pinch or double tap to zoom. */
@Composable
fun AttachmentViewer(
    title: String,
    load: LoadPreview,
    onClose: () -> Unit,
) {
    var index by remember { mutableIntStateOf(0) }
    // Kept apart from the page, so one that cannot be drawn does not take the way to the others with it.
    var pages by remember { mutableIntStateOf(1) }
    // Keeps the last page on screen while the next one loads.
    val loaded by produceState<Loaded?>(null, index) {
        val page = load.orNull(index, VIEWER_PIXELS)
        page?.let { pages = it.pageCount }
        value = Loaded(page)
    }
    ScreenScaffold(title, onBack = onClose) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val page = loaded?.page
                when {
                    loaded == null -> CircularProgressIndicator()
                    page == null ->
                        Text(
                            Strings.CANNOT_SHOW_FILE,
                            Modifier.padding(16.dp),
                            textAlign = TextAlign.Center,
                        )
                    else -> ZoomableImage(page.image, title)
                }
            }
            if (pages > 1) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Absent rather than disabled at the ends: disabled text fails the contrast check.
                    Box(Modifier.weight(1f)) {
                        if (index > 0) TextButton(onClick = { index-- }) { Text(Strings.PREVIOUS_PAGE) }
                    }
                    Text(Strings.page(index + 1, pages))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        if (index < pages - 1) TextButton(onClick = { index++ }) { Text(Strings.NEXT_PAGE) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImage(
    image: ImageBitmap,
    description: String,
) {
    var zoom by remember(image) { mutableStateOf(Zoom()) }
    var view by remember { mutableStateOf(Size.Zero) }
    val imageSize = Size(image.width.toFloat(), image.height.toFloat())
    val zoomed = zoom.scale > 1f

    fun toggle(at: Offset) {
        zoom = if (zoom.scale > 1f) Zoom() else zoom.by(DOUBLE_TAP_ZOOM, at, Offset.Zero, view, imageSize)
    }
    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged {
                // Turning the phone: the old position could lie outside the new view.
                view = it.toSize()
                zoom = Zoom()
            }.pointerInput(image) {
                detectTransformGestures { centroid, pan, factor, _ ->
                    zoom = zoom.by(factor, centroid, pan, view, imageSize)
                }
            }.pointerInput(image) {
                detectTapGestures(onDoubleTap = ::toggle)
            },
    ) {
        Image(
            image,
            description,
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offset.x
                    translationY = zoom.offset.y
                }.semantics {
                    // The gestures do not reach TalkBack: the same zoom from its actions menu.
                    val label = if (zoomed) Strings.ZOOM_OUT else Strings.ZOOM_IN
                    customActions =
                        listOf(
                            CustomAccessibilityAction(label) {
                                toggle(Offset(view.width / 2, view.height / 2))
                                true
                            },
                        )
                },
        )
    }
}

/** Zoom around the centre of the view: a point `p` from the centre is drawn at `scale * p + offset`. */
internal data class Zoom(
    val scale: Float = 1f,
    val offset: Offset = Offset.Zero,
) {
    /**
     * Zooms by [factor] keeping the point under [centroid] there and moves by [pan]. The [image], fitted into the
     * [view], moves only as far as it sticks out: a narrow receipt cannot be dragged off the screen.
     */
    fun by(
        factor: Float,
        centroid: Offset,
        pan: Offset,
        view: Size,
        image: Size,
    ): Zoom {
        val new = (scale * factor).coerceIn(1f, MAX_ZOOM)
        val c = centroid - Offset(view.width / 2, view.height / 2)
        val moved = c + pan - (c - offset) * (new / scale)
        val drawn = image * (minOf(view.width / image.width, view.height / image.height) * new)
        val maxX = ((drawn.width - view.width) / 2).coerceAtLeast(0f)
        val maxY = ((drawn.height - view.height) / 2).coerceAtLeast(0f)
        return Zoom(new, Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY)))
    }
}

// One file in memory at a time: an expense can have many, each up to 20 MB before it is drawn.
private val loading = Mutex()

// A damaged or missing file must not crash the screen that lists it.
private suspend fun LoadPreview.orNull(
    page: Int,
    maxPixels: Int,
): PreviewPage? =
    try {
        loading.withLock { this(page, maxPixels) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

// A 56 dp square on the densest phones is about 224 px wide; a long till receipt is up to five times as tall.
private const val THUMBNAIL_PIXELS = 224 * 1120

// Enough to read a zoomed receipt or an A4 page, at 16 MB of memory for the one page shown.
private const val VIEWER_PIXELS = 4_000_000

// A long till receipt fits the screen as a narrow strip: it needs a lot of zoom to fill the width.
internal const val MAX_ZOOM = 10f
private const val DOUBLE_TAP_ZOOM = 3f
