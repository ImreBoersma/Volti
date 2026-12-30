package nl.imreboersma.volti.ui

import nl.imreboersma.volti.data.PageArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinePagingTest {
    /** Pages with these numbers of lines, each line 1 high, on a screen [room] high. */
    private fun paging(room: Float, vararg lines: Int) = LinePaging(
        { lines.size },
        room,
        { lines[it] },
        height = { 1f },
    )

    private fun LinePaging.forwardFrom(start: LineAt) =
        generateSequence(start) { forward(it) }.take(50).map { screen(it) }.toList()

    private fun names(screens: List<List<LineAt>>) =
        screens.joinToString(" | ") { screen -> screen.joinToString(" ") { "${it.page}.${it.line}" } }

    @Test
    fun theNextScreenStartsWithTheLastLine() {
        val screens = paging(3f, 7).forwardFrom(LineAt(0, 0))
        assertEquals("0.0 0.1 0.2 | 0.2 0.3 0.4 | 0.4 0.5 0.6", names(screens))
    }

    @Test
    fun aScreenRunsOnIntoTheNextPage() {
        val screens = paging(3f, 2, 3).forwardFrom(LineAt(0, 0))
        assertEquals("0.0 0.1 1.0 | 1.0 1.1 1.2", names(screens))
    }

    /** Only one line fits: nothing to repeat. */
    @Test
    fun withRoomForOneLineEachTurnIsOneLine() {
        assertEquals("0.0 | 0.1 | 0.2", names(paging(1.5f, 3).forwardFrom(LineAt(0, 0))))
    }

    /** A page without lines shows whole: it is as high as the screen. The line before it is not shown again. */
    @Test
    fun aWholePageTakesAScreenOfItsOwn() {
        val heights = mapOf(1 to 3f)
        val paging = LinePaging({ 3 }, 3f, { if (it == 1) 1 else 2 }, height = { heights[it.page] ?: 1f })
        val screens = generateSequence(LineAt(0, 0)) { paging.forward(it) }.map { paging.screen(it) }.toList()
        assertEquals("0.0 0.1 | 1.0 | 2.0 2.1", names(screens))
    }

    @Test
    fun backShowsTheScreenThatEndsWithTheFirstLine() {
        val paging = paging(3f, 4, 3)
        assertEquals(LineAt(0, 2), paging.back(LineAt(1, 0)))
        assertEquals(LineAt(0, 0), paging.back(LineAt(0, 2)))
        assertEquals(LineAt(0, 0), paging.back(LineAt(0, 1)))
        assertEquals(null, paging.back(LineAt(0, 0)))
        assertEquals("with room for one line", LineAt(0, 1), paging(1f, 3).back(LineAt(0, 2)))
    }

    @Test
    fun theEndIsTheEnd() {
        assertEquals(null, paging(3f, 2).forward(LineAt(0, 0)))
        assertEquals(LineAt(1, 0), paging(3f, 4, 3).endingAt(LineAt(1, 2)))
    }

    @Test
    fun aPageThatTurnsOutNotToBeThereIsNotOnAScreen() {
        var pages = 5 // The file says five and has two. Asking for a line of page 3 shows that.
        val paging = LinePaging({ pages }, room = 10f, count = { 1 }) {
            if (it.page >= 2) pages = 2
            1f
        }
        assertEquals(listOf(LineAt(0, 0), LineAt(1, 0)), paging.screen(LineAt(0, 0)))
        assertNull(paging.forward(LineAt(0, 0)))
    }

    @Test
    fun theOuterLinesStretchToHoldMyMarks() {
        val lines = listOf(PageArea(0f, 0.2f, 1f, 0.5f), PageArea(0f, 0.5f, 1f, 0.8f))
        // A page half as wide as it is high: a mark 1.9 widths down is at 0.95 of the page.
        assertEquals(
            listOf(PageArea(0f, 0.05f, 1f, 0.5f), PageArea(0f, 0.5f, 1f, 0.95f)),
            holding(lines, 0.5f, 0.1f..1.9f),
        )
        assertEquals(lines, holding(lines, 0.5f, 0.6f..1.2f))
    }

    @Test
    fun aScreenEndsAtTheLineWithAJump() {
        val paging = LinePaging({ 1 }, room = 4f, count = { 8 }, height = { 1f }, cut = { it.line == 2 })
        assertEquals(listOf(0, 1, 2), paging.screen(LineAt(0, 0)).map { it.line })
        // Back to a screen that reaches where I am: it does not start before the jump.
        assertEquals(LineAt(0, 3), paging.endingAt(LineAt(0, 5)))
    }

    @Test
    fun aJumpIsTakenOnceAndBackReturns() {
        val turns = PageTurns()
        turns.jumps = listOf(PageJump("coda", 0, 0, fromAt = 2f, toAt = 6f))
        val jumps = LineJumps(turns) { page, at -> LineAt(page, at.toInt()) }
        val paging = LinePaging({ 1 }, room = 4f, count = { 8 }, cut = { jumps.at(it, 1) != null }) { 1f }

        val target = jumps.turn(paging, paging.screen(LineAt(0, 0)), forward = true, pageCount = 1)
        assertEquals(LineAt(0, 6), target)
        assertEquals(LineAt(0, 0), jumps.turn(paging, paging.screen(LineAt(0, 6)), forward = false, pageCount = 1))
        assertEquals("cut again", 3, paging.screen(LineAt(0, 0)).size)
        jumps.turn(paging, paging.screen(LineAt(0, 0)), forward = true, pageCount = 1)
        jumps.forget()
        assertEquals("taken: a full screen", 4, paging.screen(LineAt(0, 0)).size)
    }

    @Test
    fun aTurnAfterAJumpIsErasedPassesNoLineThatIDidNotSee() {
        val turns = PageTurns()
        turns.jumps = listOf(PageJump("coda", 0, 0, fromAt = 2f, toAt = 6f))
        val jumps = LineJumps(turns) { page, at -> LineAt(page, at.toInt()) }
        val paging = LinePaging({ 1 }, room = 4f, count = { 8 }, cut = { jumps.at(it, 1) != null }) { 1f }
        val shown = paging.screen(LineAt(0, 0))

        turns.jumps = emptyList() // Erased. The screen still ends at line 3.

        assertEquals(LineAt(0, 2), jumps.turn(paging, shown, forward = true, pageCount = 1))
    }
}
