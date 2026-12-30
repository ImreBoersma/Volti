package nl.imreboersma.volti.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StaffLinesTest {
    private val width = 800
    private val height = 1000
    private val page = IntArray(width * height) { WHITE }

    /** A dark box. With [tilt], its right end of the page lies that many rows lower than its left. */
    private fun box(left: Int, top: Int, right: Int, bottom: Int, tilt: Int = 0) {
        for (x in left until right) {
            for (y in top until bottom) page[(y + tilt * x / width) * width + x] = BLACK
        }
    }

    /** A staff of five lines of one row, 8 rows apart, from [top] to [top] + 32. */
    private fun staff(top: Int, tilt: Int = 0, right: Int = 750) {
        repeat(5) { box(50, top + it * 8, right, top + it * 8 + 1, tilt) }
    }

    /** The lines in rows of the page. */
    private fun lines() = staffLines(page, width, height).map { it.top * height to it.bottom * height }

    /** Each staff of [tops] is whole in one line, in order, and the lines join. */
    private fun assertOneLineEach(vararg tops: Int, shift: Int = 0) {
        val lines = lines()
        assertEquals("$lines", tops.size, lines.size)
        tops.zip(lines).forEach { (top, line) ->
            assertTrue("staff at $top in $line", line.first <= top + shift && line.second >= top + shift + 32)
        }
        lines.zipWithNext().forEach { (above, below) -> assertEquals(above.second, below.first, 0.5f) }
    }

    @Test
    fun eachStaffIsALine() {
        intArrayOf(100, 200, 300, 400).forEach { staff(it) }
        assertOneLineEach(100, 200, 300, 400)
    }

    /** A scan that lay askew: a staff line steps down and never fills one row. */
    @Test
    fun aCrookedPageGivesTheSameLines() {
        intArrayOf(100, 200, 300).forEach { staff(it, tilt = 16) }
        assertOneLineEach(100, 200, 300, shift = 8) // At the middle of the page.
    }

    /** What is written under a staff and above the next one stays with its own staff. Not simply halfway. */
    @Test
    fun theBorderIsWhereThePageIsEmptiest() {
        staff(100)
        box(100, 140, 130, 175) // A low note under the first staff.
        staff(220)
        box(300, 205, 380, 215) // A tempo just above the second staff.
        val border = lines().first().second
        assertTrue("between the note and the tempo: $border", border in 175f..205f)
    }

    /** The first and the last line keep every end of a tilted page, and up to about 2.8 degrees. */
    @Test
    fun theOuterLinesHoldATiltedPage() {
        for (tilt in intArrayOf(-32, -12, 12, 32)) {
            page.fill(WHITE)
            intArrayOf(150, 250, 350).forEach { staff(it, tilt = tilt) }
            val lines = lines()
            assertEquals("tilt $tilt: $lines", 3, lines.size)
            // How far the two drawn ends of a staff lie below where it starts on the left of the page.
            val ends = listOf(50, 749).map { tilt * it / width }
            assertTrue("tilt $tilt, top: $lines", lines.first().first <= 150 + ends.min())
            assertTrue("tilt $tilt, bottom: $lines", lines.last().second >= 383 + ends.max())
        }
    }

    /** Dust at the top and the bottom of a scan does not make the outer lines taller. */
    @Test
    fun aSpeckIsNoMusic() {
        staff(400)
        staff(500)
        box(10, 3, 12, 5)
        box(700, 990, 702, 992)
        assertEquals(400f, lines().first().first, 0.5f)
        assertEquals(533f, lines().last().second, 0.5f)
    }

    /** A line of a poor scan can be gone. The staff is still one staff. */
    @Test
    fun aStaffWithAFaintLineMissingStaysOne() {
        staff(100)
        repeat(5) { if (it != 2) box(50, 200 + it * 8, 750, 201 + it * 8) }
        staff(300)
        assertOneLineEach(100, 200, 300)
    }

    /** The last line of a piece can stop halfway. */
    @Test
    fun aShortLastStaffIsALine() {
        staff(100)
        staff(200)
        staff(300, right = 280) // A bit more than a quarter of the page.
        assertOneLineEach(100, 200, 300)
    }

    @Test
    fun aPageWithoutStavesHasNoLines() {
        assertEquals(emptyList<PageArea>(), staffLines(page, width, height))
        box(50, 100, 750, 102) // A rule under a title, and a few words.
        box(200, 300, 600, 320)
        assertEquals(emptyList<PageArea>(), staffLines(page, width, height))
    }

    private companion object {
        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}
