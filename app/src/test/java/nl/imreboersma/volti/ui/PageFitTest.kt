package nl.imreboersma.volti.ui

import androidx.compose.ui.unit.IntSize
import nl.imreboersma.volti.data.PageArea
import org.junit.Assert.assertEquals
import org.junit.Test

class PageFitTest {
    /** A portrait page on a taller screen: 1400 px high, centred in 2000, so 300 px above and below. */
    private val whole = PageFit(PageArea.WHOLE, 1000, 1400, IntSize(1000, 2000))

    @Test
    fun aPagesMiddleIsTheScreensMiddle() = assertEquals("the middle", 0.5f, whole.toScreen(0.5f), 1e-4f)

    @Test
    fun aPagesTopIsBelowTheSpaceAboveIt() = assertEquals("below 300 of 2000 px", 0.15f, whole.toScreen(0f), 1e-4f)

    @Test
    fun aCroppedPagesMusicFillsTheScreen() {
        val cropped = PageFit(PageArea(0f, 0.1f, 1f, 0.9f), 1000, 2000, IntSize(1000, 2000))
        assertEquals("the music's top at the screen's", 0f, cropped.toScreen(0.1f), 1e-4f)
        assertEquals("a third down the screen", 0.1f + 0.8f / 3, cropped.toPage(1f / 3), 1e-4f)
    }

    @Test
    fun theLineDraggedIsWhereItIsOnThePageAndBack() =
        assertEquals("the same place", 0.3f, whole.toScreen(whole.toPage(0.3f)), 1e-4f)

    @Test
    fun theLineOutsideThePageIsItsEdge() = assertEquals("the page's top", 0f, whole.toPage(0.05f), 0f)

    /** A wide page, with space above and below it. The line stays on the page, not in the space beside it. */
    @Test
    fun theLineStaysOnThePage() {
        val wide = PageFit(PageArea.WHOLE, 1000, 500, IntSize(1000, 2000))
        assertEquals("from the page's top", 0.375f, wide.range.start, 1e-4f)
        assertEquals("to its bottom", 0.625f, wide.range.endInclusive, 1e-4f)
    }

    @Test
    fun aBoxWithNoHeightStillHasAPlaceForTheLine() {
        // No height for a moment in the layout, as a window resizes. The line is in the middle, and nothing crashes.
        val flat = PageFit(PageArea.WHOLE, 1000, 1400, IntSize(1000, 0))
        assertEquals("the middle", MIDDLE, HalfTurnLine(1, 0, flat, y = 0.3f).split, 0f)
    }
}
