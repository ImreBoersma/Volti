package nl.imreboersma.volti.ui

import nl.imreboersma.volti.data.PageArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharpPartTest {
    private fun near(what: String, expected: Float, actual: Float) = assertEquals(what, expected, actual, 0.001f)

    @Test
    fun theWholePageNeedsNothingSharp() {
        assertNull("nothing to sharpen", sharpPart(Enlarged.NONE, PageArea.WHOLE, 1000, 1600, 1000f, 1600f))
    }

    @Test
    fun twiceEnlargedAtTheTopLeftIsThePagesTopLeftQuarterOnTheWholeScreen() {
        val part = sharpPart(Enlarged(2f, 0f, 0f), PageArea.WHOLE, 1000, 1600, 1000f, 1600f)!!
        near("from the page's left edge", 0f, part.area.left)
        near("to its middle across", 0.5f, part.area.right)
        near("to its middle down", 0.5f, part.area.bottom)
        assertEquals(
            "the screen's size",
            1000 to 1600,
            part.width to part.height,
        ) // Rendered at the size of the screen, so it is as sharp as the screen.
        near("on screen from the left edge", 0f, part.left)
    }

    @Test
    fun aCroppedPageGivesItsPartOfTheWholePage() {
        // The crop shows 0.1..0.9 of the page across. It is enlarged two times and moved to its right half.
        val part = sharpPart(Enlarged(2f, -1000f, 0f), PageArea(0.1f, 0f, 0.9f, 1f), 800, 1600, 1000f, 1600f)!!
        // The bitmap is 800 wide in a 1000 box: it starts at 100. The box's right half (500..1000) shows 500..900 of it.
        near("from the middle of the crop", 0.1f + 0.8f * (400f / 800f), part.area.left)
        near("to the crop's right edge", 0.9f, part.area.right)
        near("on screen from the left edge", 0f, part.left) // On screen from the left edge,
        assertEquals("as wide as the page", 800, part.width) // up to where the page ends: beside it is no music.
    }

    @Test
    fun aSliverAtThePagesEdgeStaysSoft() {
        // The page is 800 wide in a 1000 box (100..900). Enlarged four times, the screen shows 896..1146 of the box.
        // That is half a hundredth of the page, too thin to render. Not the whole page, squeezed into that strip.
        assertNull(
            "stays enlarged, softer",
            sharpPart(Enlarged(4f, -3584f, 0f), PageArea.WHOLE, 800, 1600, 1000f, 1600f),
        )
    }

    /**
     * Two pages, each 1000 x 1600, side by side on a 2000 x 1600 screen. Enlarged two times at the screen's top left,
     * the right page does not show. Moved to the middle, the right page's left quarter shows on the right half.
     */
    @Test
    fun theRightOfTwoPagesGivesItsOwnPart() {
        fun right(enlarged: Enlarged) =
            sharpPart(enlarged, PageArea.WHOLE, 1000, 1600, 1000f, 1600f, 2000f, 1600f, boxLeft = 1000f)
        assertNull("not on screen", right(Enlarged(2f, 0f, 0f)))
        val part = right(Enlarged(2f, -1000f, 0f))!!
        near("from the page's left edge", 0f, part.area.left)
        near("to a half across", 0.5f, part.area.right)
        near("on screen from the middle", 1000f, part.left)
        assertEquals("the right half of the screen", 1000 to 1600, part.width to part.height)
    }
}
