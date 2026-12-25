package io.github.revocx35.frigatemobile.ui.cameras

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomTest {
    private val size = IntSize(1000, 500)
    private val center = Offset(500f, 250f)

    /** Where the content point [p] (px in the box before any zoom) is drawn. */
    private fun Zoom.shows(p: Offset): Offset = center + offset + (p - center) * scale

    @Test fun pointUnderTheFingersStays() {
        val finger = Offset(700f, 200f)
        val zoom = Zoom().by(2f, finger, Offset.Zero, size)
        assertEquals(finger, zoom.shows(finger))
        // Also when it is already zoomed in: the same finger now covers another part of the picture.
        val closer = zoom.by(1.5f, Offset(300f, 300f), Offset.Zero, size)
        assertEquals(3f, closer.scale)
        assertEquals(Offset(300f, 300f), closer.shows(Offset(500f, 250f)))
    }

    @Test fun picturesEdgeNeverLeavesTheEdgeOfTheBox() {
        val right = Zoom().by(2f, center, Offset.Zero, size).by(1f, center, Offset(9_999f, -9_999f), size)
        assertEquals(0f, right.shows(Offset.Zero).x)
        assertEquals(500f, right.shows(Offset(0f, 500f)).y)
    }

    @Test fun neverSmallerThanTheBoxAndCenteredAgainAtFullSize() {
        val zoomed = Zoom().by(3f, Offset(900f, 100f), Offset.Zero, size)
        val small = zoomed.by(0.01f, Offset(100f, 100f), Offset(50f, 50f), size)
        assertEquals(1f, small.scale)
        assertEquals(0f, small.offset.getDistance())
        assertEquals(8f, zoomed.by(100f, center, Offset.Zero, size).scale)
    }
}
