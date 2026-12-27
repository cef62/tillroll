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
        assertEquals(Zoom(2f, Offset(-25f, 0f)), Zoom().by(2f, Offset(75f, 100f), Offset.Zero, view))
    }

    @Test
    fun panStopsAtTheEdges() {
        val zoomed = Zoom().by(2f, centre, Offset.Zero, view)
        assertEquals(Offset(50f, -100f), zoomed.by(1f, centre, Offset(999f, -999f), view).offset)
        assertEquals(Zoom(), Zoom().by(1f, centre, Offset(30f, 30f), view), "nothing to pan at full view")
    }

    @Test
    fun zoomIsBoundedAndZoomingOutRecentres() {
        assertEquals(MAX_ZOOM, Zoom().by(1_000f, centre, Offset.Zero, view).scale)
        assertEquals(Zoom(), Zoom(3f, Offset(80f, 150f)).by(0.01f, centre, Offset.Zero, view))
    }

    @Test
    fun pickerDatesRoundTripWhateverThePhonesZone() {
        for (day in listOf(LocalDate(1900, 1, 1), LocalDate(2028, 2, 29), LocalDate(2100, 12, 31))) {
            assertEquals(day, pickerDate(day.toPickerMillis()))
        }
        assertEquals(LocalDate(2027, 1, 14), pickerDate(1_799_884_800_000))
    }
}
