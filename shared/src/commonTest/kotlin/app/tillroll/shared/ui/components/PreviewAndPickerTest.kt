package app.tillroll.shared.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class PreviewAndPickerTest {
    private val view = Size(100f, 200f)
    private val centre = Offset(50f, 100f)

    @Test
    fun zoomKeepsThePointUnderTheFingers() {
        // 25 px right of the centre, drawn at 2 * 25 - 25 = 25 px right of it again.
        assertEquals(Zoom(2f, Offset(-25f, 0f)), Zoom().by(2f, Offset(75f, 100f), Offset.Zero, view, view))
    }

    @Test
    fun panStopsAtTheEdges() {
        val zoomed = Zoom().by(2f, centre, Offset.Zero, view, view)
        assertEquals(Offset(50f, -100f), zoomed.by(1f, centre, Offset(999f, -999f), view, view).offset)
        assertEquals(Zoom(), Zoom().by(1f, centre, Offset(30f, 30f), view, view), "nothing to pan at full view")
    }

    // Copilot (PR 39): bounds from the view alone let a narrow receipt leave the screen.
    @Test
    fun aNarrowReceiptMovesOnlyAsFarAsItSticksOut() {
        // Fitted 70 x 700, at 3x 210 x 2100 in a 400 x 700 view: nothing to pan sideways, 700 px up or down.
        val screen = Size(400f, 700f)
        val middle = Offset(200f, 350f)
        val zoomed = Zoom().by(3f, middle, Offset(999f, 9_999f), screen, Size(100f, 1_000f))
        assertEquals(Zoom(3f, Offset(0f, 700f)), zoomed)
        // At 10x it is 700 px wide, 150 px over each side.
        val wide = Zoom().by(10f, middle, Offset(999f, 0f), screen, Size(100f, 1_000f))
        assertEquals(150f, wide.offset.x, 0.01f)
    }

    @Test
    fun zoomIsBoundedAndZoomingOutRecentres() {
        assertEquals(MAX_ZOOM, Zoom().by(1_000f, centre, Offset.Zero, view, view).scale)
        assertEquals(Zoom(), Zoom(3f, Offset(80f, 150f)).by(0.01f, centre, Offset.Zero, view, view))
    }

    @Test
    fun pickerDatesRoundTripWhateverThePhonesZone() {
        for (day in listOf(LocalDate(1900, 1, 1), LocalDate(2028, 2, 29), LocalDate(2100, 12, 31))) {
            assertEquals(day, pickerDate(day.toPickerMillis()))
        }
        assertEquals(LocalDate(2027, 1, 14), pickerDate(1_799_884_800_000))
    }
}
