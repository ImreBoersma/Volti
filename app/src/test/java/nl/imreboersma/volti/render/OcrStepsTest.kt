package nl.imreboersma.volti.render

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrStepsTest {
    /** A map of [width] by [height] with [value] in the rectangle from [left], [top] to [right], [bottom]. */
    private fun map(width: Int, height: Int, vararg blocks: Pair<PixelBox, Float>) = FloatArray(width * height).also {
        for ((box, value) in blocks) {
            for (y in box.top until box.bottom) for (x in box.left until box.right) it[y * width + x] = value
        }
    }

    @Test
    fun aLineOfTextGrowsBackToTheSizeOfItsLetters() {
        val line = map(20, 10, PixelBox(4, 3, 12, 7) to 0.9f)
        // 8 by 4 pixels: it grows by 8 * 4 * 1.5 / 24 = 2 on each side.
        assertEquals(listOf(PixelBox(2, 1, 14, 9)), textRegions(line, 20, 10))
    }

    @Test
    fun aRegionStaysInsideTheMap() {
        val line = map(20, 10, PixelBox(0, 0, 8, 4) to 0.9f)
        assertEquals(listOf(PixelBox(0, 0, 10, 6)), textRegions(line, 20, 10))
    }

    @Test
    fun specksAndDoubtfulRegionsAreNoText() {
        val page = map(20, 10, PixelBox(1, 1, 3, 3) to 0.9f, PixelBox(8, 3, 16, 7) to 0.5f)
        assertEquals(emptyList<PixelBox>(), textRegions(page, 20, 10))
    }

    @Test
    fun onlyTheRegionsNearestTheTopAreRead() {
        val page = map(
            20,
            30,
            PixelBox(2, 22, 18, 26) to 0.9f,
            PixelBox(2, 2, 18, 6) to 0.9f,
            PixelBox(2, 12, 18, 16) to 0.9f,
        )
        assertEquals(listOf(0, 10), textRegions(page, 20, 30, max = 2).map { it.top })
    }

    @Test
    fun twoLinesApartAreTwoRegions() {
        val page = map(20, 20, PixelBox(2, 2, 18, 6) to 0.9f, PixelBox(2, 12, 18, 16) to 0.9f)
        assertEquals(2, textRegions(page, 20, 20).size)
    }

    @Test
    fun aLetterTwiceInARowIsOneUnlessNoLetterIsBetween() {
        val letters = listOf("a", "b", " ")
        // Each step: no letter, a, b, space.
        val steps = listOf(
            floatArrayOf(0.1f, 0.9f, 0f, 0f), // a
            floatArrayOf(0.1f, 0.7f, 0f, 0f), // a again: the same a
            floatArrayOf(0.9f, 0.1f, 0f, 0f), // no letter
            floatArrayOf(0.1f, 0.8f, 0f, 0f), // a: a new one
            floatArrayOf(0f, 0f, 1f, 0f), // b
            floatArrayOf(0f, 0f, 0f, 1f), // a space at the end goes
        )
        val (text, sure) = decodeText(steps.reduce(FloatArray::plus), steps.size, 4, letters)
        assertEquals("aab", text)
        assertEquals("the space does not count", (0.9f + 0.8f + 1f) / 3, sure, 1e-6f)
    }

    @Test
    fun noLettersIsNotSure() {
        assertEquals("" to 0f, decodeText(floatArrayOf(1f, 0f, 1f, 0f), 2, 2, listOf("a")))
    }

    /** #113: a name and a stamp just under it, found as one block, are cut where the rows have no ink. */
    @Test
    fun twoLinesAreCutWhereTheyMeet() {
        assertEquals(4, cutRow(intArrayOf(5, 9, 8, 7, 1, 6, 9, 8, 5)))
        // The gap at the edge is the margin of one line, not where two lines meet.
        assertEquals(3, cutRow(intArrayOf(0, 9, 9, 2, 3, 9, 9, 9, 0)))
        assertEquals(0, cutRow(intArrayOf(4)))
        assertEquals(1, cutRow(intArrayOf(4, 2, 4)))
    }
}
