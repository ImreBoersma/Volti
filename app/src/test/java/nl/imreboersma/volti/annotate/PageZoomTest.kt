package nl.imreboersma.volti.annotate

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class PageZoomTest {
    private fun shown(zoom: PageZoom, page: Offset) = page * zoom.scale + zoom.offset

    @Test
    fun thePointUnderTheFingersStaysUnderThem() {
        val zoom = PageZoom()
        val fingers = Offset(300f, 500f)
        zoom.transform(fingers, Offset.Zero, 2f, 1000f, 1600f)
        assertEquals("twice as large", 2f, zoom.scale)
        assertEquals(
            "still under the fingers",
            fingers,
            shown(zoom, fingers),
        ) // The page point at the fingers is still there.
    }

    @Test
    fun itGoesNoFurtherThanFourTimesNorSmallerThanTheWholePage() {
        val zoom = PageZoom()
        repeat(5) { zoom.transform(Offset(500f, 800f), Offset.Zero, 2f, 1000f, 1600f) }
        assertEquals("no further than four times", MAX_ZOOM, zoom.scale)
        repeat(5) { zoom.transform(Offset(500f, 800f), Offset.Zero, 0.5f, 1000f, 1600f) }
        assertEquals("no smaller than the whole page", 1f, zoom.scale)
        assertEquals("the whole page in place", Offset.Zero, zoom.offset)
    }

    @Test
    fun thePageAlwaysCoversTheScreen() {
        val zoom = PageZoom()
        zoom.transform(Offset(0f, 0f), Offset.Zero, 2f, 1000f, 1600f)
        zoom.transform(Offset(0f, 0f), Offset(5000f, 5000f), 1f, 1000f, 1600f) // Dragged far to the bottom right:
        assertEquals(
            "the top-left corner at the screen's",
            Offset.Zero,
            zoom.offset,
        ) // its top-left corner stops at the screen's.
        zoom.transform(Offset(0f, 0f), Offset(-5000f, -5000f), 1f, 1000f, 1600f) // And the other way:
        assertEquals(
            "the bottom-right corner at the screen's",
            Offset(-1000f, -1600f),
            zoom.offset,
        ) // its bottom-right corner stops at the screen's.
    }

    @Test
    fun aPageInHalvesDoesntZoom() {
        val zoom = PageZoom()
        zoom.transform(Offset(500f, 800f), Offset.Zero, 2f, 1000f, 1600f)
        zoom.allow(whole = false) // A half turn: two pages share the screen.
        assertEquals("back to the whole page on a half turn", 1f, zoom.scale)
        zoom.transform(Offset(500f, 800f), Offset.Zero, 2f, 1000f, 1600f)
        assertEquals("no zoom on a page in halves", 1f, zoom.scale)
        zoom.allow(whole = true)
        zoom.transform(Offset(500f, 800f), Offset.Zero, 2f, 1000f, 1600f)
        assertEquals("zooming again on a whole page", 2f, zoom.scale)
    }

    @Test
    fun withoutFingersItZoomsTwiceThenFourTimesAroundTheMiddle() {
        val zoom = PageZoom()
        zoom.measured(1000f, 1600f)
        val middle = Offset(500f, 800f)
        zoom.zoomIn()
        assertEquals("twice first", 2f, zoom.scale)
        assertEquals(
            "the middle stays at twice",
            middle,
            shown(zoom, middle),
        ) // The middle of the page stays in the middle.
        zoom.zoomIn()
        assertEquals("then four times", MAX_ZOOM, zoom.scale)
        assertEquals("the middle stays at four times", middle, shown(zoom, middle))
        zoom.zoomIn()
        assertEquals("no further than four times", MAX_ZOOM, zoom.scale) // No further.
        zoom.reset()
        assertEquals("the whole page after a reset", 1f, zoom.scale)
    }
}
