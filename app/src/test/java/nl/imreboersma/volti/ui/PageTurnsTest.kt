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

    /** The check of the milestone: a D.S. three pages back, one turn to the segno, then forward from there. */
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

    /** A repeat within one page. There is nothing to turn to, so a turn goes forward. */
    @Test
    fun aJumpToItsOwnPageTurnsOn() {
        val turns = turns(PageJump("repeat", from = 1, to = 1))
        turns.on(2)
        assertEquals(2, turns.current)
        assertEquals(listOf(3), turns.ahead(pages, halfTurns = false))
    }

    /** "From the top" after the D.C.: back through the half view to the first page, and the D.C. is there again. */
    @Test
    fun withHalfTurnsBackToTheFirstPageBringsTheJumpsBack() {
        val turns = turns(PageJump("dc", from = 2, to = 0))
        turns.on(4, half = true)
        turns.on(half = true)
        assertEquals("the D.C. taken: its target's top over page 3", 0, turns.top)
        turns.on(3, half = true)
        assertEquals("page 2 whole again", 1, turns.current)
        turns.back(pages, halfTurns = true)
        turns.back(pages, halfTurns = true)
        assertEquals("the first page", 0, turns.current)
        turns.on(5, half = true)
        assertEquals("the D.C. once more", 0, turns.top)
        assertTrue(turns.half)
    }

    /** An undo of the second of two jumps from the first page restores only that jump. The first stays taken. */
    @Test
    fun undoingAJumpFromTheFirstPageKeepsTheOthersTaken() {
        val turns = turns(PageJump("first", from = 0, to = 2), PageJump("second", from = 0, to = 3))
        turns.on()
        assertEquals("the first jump", 2, turns.current)
        turns.plain(-2, pages)
        turns.on()
        assertEquals("the second jump", 3, turns.current)
        turns.back(pages, halfTurns = false)
        assertEquals("undone: the first page again", 0, turns.current)
        assertEquals("the first jump still taken", setOf("first"), turns.spentJumps)
    }

    /** Back from the whole segno page: the half view that the jump showed. Back again undoes the jump. */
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

    @Test
    fun aTurnPastTheEndKeepsTheHalfViewToGoBackTo() {
        val turns = turns(PageJump("coda", from = 5, to = pages - 1)) // To the Coda on the last page.
        repeat(5) { turns.on(2, half = true) } // Through the half views to page 5.
        turns.on(2, half = true) // The half view with the Coda on top, then the Coda whole.
        assertEquals(pages - 1, turns.current)
        assertFalse("the end", turns.forward(pages, halfTurns = true))
        turns.back(pages, halfTurns = true)
        assertTrue("back to the half view I came from", turns.half)
        assertEquals("page 5, with the Coda on top", 5 to pages - 1, turns.current to turns.top)
    }

    /** I return to it from the next score in a setlist. A turn forward from the end goes there, not round again. */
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
