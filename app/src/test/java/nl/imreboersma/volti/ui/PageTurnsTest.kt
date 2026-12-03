package nl.imreboersma.volti.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTurnsTest {
    private val pages = 8

    private fun turns(vararg jumps: PageJump) = PageTurns().apply { this.jumps = jumps.toList() }

    private fun PageTurns.on(times: Int = 1, half: Boolean = false) = repeat(times) { forward(pages, half) }

    @Test
    fun withoutJumpsATurnIsThePageAfter() {
        val turns = turns()
        turns.on(3)
        assertEquals(3, turns.current)
    }

    /** The milestone's check: a D.S. three pages back, one turn to the segno, then on from there. */
    @Test
    fun aDsThreePagesBackGoesToTheSegnoOnceThenOn() {
        val turns = turns(PageJump("ds", from = 5, to = 2))
        turns.on(5)
        assertEquals("at the D.S.", 5, turns.current)
        turns.on()
        assertEquals("one turn to the segno", 2, turns.current)
        turns.on(3)
        assertEquals("on from the segno, past the spent D.S.", 5, turns.current)
        turns.on()
        assertEquals("the second time, the page after", 6, turns.current)
    }

    @Test
    fun twoJumpsOnOnePageAreTakenInTurn() {
        val turns = turns(PageJump("repeat", from = 1, to = 0), PageJump("ds", from = 1, to = 0))
        turns.on()
        turns.on()
        assertEquals("the repeat", 0, turns.current)
        turns.on(2)
        assertEquals("then the D.S.", 0, turns.current)
        turns.on(2)
        assertEquals("then on", 2, turns.current)
    }

    @Test
    fun aDcToTheFirstPageDoesNotLoop() {
        val turns = turns(PageJump("dc", from = 3, to = 0))
        turns.on(4)
        assertEquals("D.C.", 0, turns.current)
        turns.on(4)
        assertEquals("past the spent D.C.", 4, turns.current)
    }

    @Test
    fun aBackTurnRightAfterAJumpUndoesIt() {
        val turns = turns(PageJump("ds", from = 5, to = 2))
        turns.on(6)
        assertTrue(turns.back(pages, halfTurns = false))
        assertEquals("back at the D.S.", 5, turns.current)
        turns.on()
        assertEquals("and the jump is there again", 2, turns.current)
    }

    @Test
    fun aBackTurnLaterIsThePageBefore() {
        val turns = turns(PageJump("ds", from = 5, to = 2))
        turns.on(7)
        turns.back(pages, halfTurns = false)
        assertEquals(2, turns.current)
    }

    @Test
    fun backAtTheFirstPageTheJumpsComeBack() {
        val turns = turns(PageJump("ds", from = 2, to = 1))
        turns.on(3)
        turns.on(1)
        turns.back(pages, halfTurns = false) // Out of the undo: back to the D.S. page.
        turns.back(pages, halfTurns = false)
        turns.back(pages, halfTurns = false)
        assertEquals(0, turns.current)
        turns.on(3)
        assertEquals("the D.S. again", 1, turns.current)
    }

    @Test
    fun aHalfTurnShowsTheTargetsTopOverTheEndOfThisPage() {
        val turns = turns(PageJump("ds", from = 5, to = 2))
        turns.on(10, half = true)
        assertEquals("half turns up to the D.S.", 5, turns.current)
        assertFalse(turns.half)
        turns.on(half = true)
        assertTrue("half", turns.half)
        assertEquals("the D.S. page below", 5, turns.current)
        assertEquals("the segno's top above", 2, turns.top)
        turns.on(half = true)
        assertEquals("the segno whole", 2, turns.current)
        assertFalse(turns.half)
    }

    @Test
    fun aHalfJumpUndoneIsTheWholePageWithTheJump() {
        val turns = turns(PageJump("ds", from = 1, to = 0))
        turns.on(2, half = true)
        turns.on(half = true)
        assertEquals(0, turns.top)
        turns.back(pages, halfTurns = true)
        assertEquals(1, turns.current)
        assertFalse(turns.half)
        turns.on(half = true)
        assertEquals("the jump again", 0, turns.top)
    }

    @Test
    fun theLastPageWithAJumpStillTurns() {
        val turns = turns(PageJump("dc", from = pages - 1, to = 0))
        turns.on(pages - 1)
        assertTrue(turns.forward(pages, halfTurns = false))
        assertEquals(0, turns.current)
        turns.on(pages - 1)
        assertFalse("then the end", turns.forward(pages, halfTurns = false))
    }

    /** A repeat within one page: nothing to turn to, so a turn goes on. */
    @Test
    fun aJumpToItsOwnPageTurnsOn() {
        val turns = turns(PageJump("repeat", from = 1, to = 1))
        turns.on(2)
        assertEquals(2, turns.current)
        assertEquals(listOf(3), turns.ahead(pages, halfTurns = false))
    }

    /** Back from the segno whole: the half view the jump showed, and back again undoes the jump. */
    @Test
    fun withHalfTurnsBackFromTheTargetWholeIsTheHalfViewThenTheJumpPage() {
        val turns = turns(PageJump("ds", from = 5, to = 2))
        turns.on(10, half = true)
        turns.on(half = true)
        turns.on(half = true)
        assertEquals("the segno whole", 2, turns.current)
        turns.back(pages, halfTurns = true)
        assertTrue("half again", turns.half)
        assertEquals("the D.S. page below", 5, turns.current)
        assertEquals("the segno's top above", 2, turns.top)
        turns.back(pages, halfTurns = true)
        assertEquals("the D.S. page whole", 5, turns.current)
        assertFalse(turns.half)
        turns.on(half = true)
        assertEquals("and the jump to take again", 2, turns.top)
    }

    /** Come back to from the next score in a setlist: a turn on from the end goes there, not round again. */
    @Test
    fun allSpentATurnFromTheEndIsTheEnd() {
        val turns = turns(PageJump("dc", from = pages - 1, to = 0))
        turns.startAt(pages - 1)
        turns.spendAll()
        assertFalse(turns.forward(pages, halfTurns = false))
    }

    @Test
    fun aJumpBeyondTheScoreIsLeftOut() {
        val turns = turns(PageJump("gone", from = 1, to = 20))
        turns.on(2)
        assertEquals(2, turns.current)
    }

    @Test
    fun aPlainTurnPassesJumps() {
        val turns = turns(PageJump("ds", from = 1, to = 0))
        turns.on()
        turns.plain(+1, pages)
        assertEquals(2, turns.current)
        assertTrue("not spent", turns.spentJumps.isEmpty())
    }

    @Test
    fun aheadIncludesTheTargetAndTheWayBack() {
        val turns = turns(PageJump("ds", from = 5, to = 2))
        turns.on(5)
        assertEquals(listOf(2), turns.ahead(pages, halfTurns = false))
        turns.on()
        assertEquals(listOf(3, 5), turns.ahead(pages, halfTurns = false))
    }
}
