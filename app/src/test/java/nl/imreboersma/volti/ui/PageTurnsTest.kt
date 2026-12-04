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

    private fun PageTurns.onPairs(count: Int, times: Int = 1) = repeat(times) { forward(count, false, pairs = true) }

    /** Two pages show: a turn goes on two, as a book on the stand. */
    @Test
    fun twoPagesTurnTwoAtATime() {
        val turns = turns()
        turns.onPairs(pages, 3)
        assertEquals("pages 7 and 8", 6, turns.current)
        assertFalse("the end of the score", turns.forward(pages, false, pairs = true))
        assertTrue(turns.back(pages, false, pairs = true))
        assertEquals("back a whole pair", 4, turns.current)
    }

    /** An odd number of pages: the last page shows alone, on the left. */
    @Test
    fun theLastOfAnOddNumberOfPagesShowsAlone() {
        val turns = turns()
        turns.onPairs(5, 2)
        assertEquals(4, turns.current)
        assertFalse(turns.forward(5, false, pairs = true))
    }

    /** A jump from the right page puts its target on the left. A back turn right after it undoes it. */
    @Test
    fun aJumpFromTheRightPagePutsItsTargetOnTheLeft() {
        val turns = turns(PageJump("ds", from = 5, to = 2))
        turns.onPairs(pages, 2)
        assertEquals("pages 5 and 6", 4, turns.current)
        turns.onPairs(pages)
        assertEquals("the segno on the left", 2, turns.current)
        assertTrue(turns.back(pages, false, pairs = true))
        assertEquals("undone", 4, turns.current)
        turns.onPairs(pages, 2)
        assertEquals("on from the segno, past the spent D.S.", 4, turns.current)
    }

    /** After a jump to an odd page the pairs go on from there; back from the second pair goes to the first page. */
    @Test
    fun backFromAShiftedPairStopsAtTheFirstPage() {
        val turns = PageTurns(current = 1)
        assertTrue(turns.back(pages, false, pairs = true))
        assertEquals(0, turns.current)
        assertFalse(turns.back(pages, false, pairs = true))
    }

    /** What a turn from two pages can show next: the next pair whole, rendered before I turn. */
    @Test
    fun theNextPairIsAhead() {
        assertEquals(listOf(2, 3), turns().ahead(pages, false, pairs = true))
        val jumping = turns(PageJump("ds", from = 1, to = 6))
        assertEquals(listOf(6, 7), jumping.ahead(pages, false, pairs = true))
    }

    /** A repeat back to the left page while both show: I play it in view, and the next turn goes on to the next pair. */
    @Test
    fun aJumpToAPageOnScreenIsNoTurn() {
        val turns = turns(PageJump("repeat", from = 1, to = 0))
        turns.onPairs(pages)
        assertEquals("pages 3 and 4 at the first press", 2, turns.current)
    }

    /**
     * In the half view of a jump, the tablet turns on its side: two pages show the page I read, and the jump waits for
     * the next turn.
     */
    @Test
    fun aHalfViewOfAJumpBecomesWholeWithTheJumpStillToTake() {
        val turns = turns(PageJump("ds", from = 5, to = 2))
        turns.on(5)
        turns.on(half = true)
        assertTrue("the top of the segno shows", turns.half && turns.top == 2)
        turns.whole()
        assertEquals("the page I read, whole", 5 to false, turns.current to turns.half)
        turns.onPairs(pages)
        assertEquals("the turn takes the jump", 2, turns.current)
    }

    /** A half view without a jump becomes whole at the page I read. */
    @Test
    fun aHalfViewBecomesWholeAtThePageIRead() {
        val turns = turns()
        turns.on(3)
        turns.on(half = true)
        turns.whole()
        assertEquals(3 to false, turns.current to turns.half)
    }

    /** Two pages, as left to right on screen. In a half view, the next page goes beside the page I read. */
    private fun PageTurns.shown() = when {
        !half -> current to current + 1
        reading == current -> current to top
        else -> top to reading
    }

    private fun PageTurns.halfOnPairs(count: Int = pages) = forward(count, true, pairs = true)

    /** The check of #94: the left page turns first, then the right. */
    @Test
    fun withHalfTurnsTheLeftPageTurnsFirstThenTheRight() {
        val turns = turns()
        assertTrue(turns.halfOnPairs())
        assertEquals("page 3 on the left, page 2 still on the right", 2 to 1, turns.shown())
        assertTrue(turns.halfOnPairs())
        assertEquals("then page 4 on the right", 2 to 3, turns.shown())
        assertFalse(turns.half)
    }

    @Test
    fun withHalfTurnsBackIsTheWholePairBefore() {
        val turns = turns()
        turns.halfOnPairs()
        assertTrue("back from a half view", turns.back(pages, true, pairs = true))
        assertEquals(0 to 1, turns.shown())
        assertFalse(turns.half)
        repeat(4) { turns.halfOnPairs() }
        assertTrue("back from a whole pair: no half view", turns.back(pages, true, pairs = true))
        assertEquals(2 to 3, turns.shown())
        assertFalse(turns.half)
    }

    @Test
    fun withHalfTurnsTheLastPairEndsTheScore() {
        val turns = turns()
        repeat(6) { assertTrue(turns.halfOnPairs()) }
        assertEquals(6 to 7, turns.shown())
        assertFalse("the end of the score", turns.halfOnPairs())
        assertEquals(6 to 7, turns.shown())
    }

    /** At an odd end, 5 | 4 and then 5 alone, as without half turns. */
    @Test
    fun withHalfTurnsTheLastOfAnOddNumberOfPagesShowsAlone() {
        val turns = turns()
        repeat(3) { turns.halfOnPairs(5) }
        assertEquals(4 to 3, turns.shown())
        assertTrue(turns.halfOnPairs(5))
        assertEquals(4, turns.current)
        assertFalse(turns.half)
        assertFalse("the end of the score", turns.halfOnPairs(5))
    }

    @Test
    fun withHalfTurnsTheNextPairIsAhead() {
        val turns = turns()
        assertEquals(listOf(2, 3), turns.ahead(pages, true, pairs = true))
        turns.halfOnPairs()
        assertEquals(listOf(2, 3), turns.ahead(pages, true, pairs = true))
    }

    /** Right after the pair of a jump became whole, back undoes the jump, also with half turns. */
    @Test
    fun withHalfTurnsBackRightAfterAJumpUndoesIt() {
        val turns = turns(PageJump("ds", from = 1, to = 5))
        turns.halfOnPairs()
        assertEquals("the target on the left, beside page 2", 5 to 1, turns.shown())
        turns.halfOnPairs()
        assertEquals(5 to 6, turns.shown())
        assertTrue(turns.back(pages, true, pairs = true))
        assertEquals("where I took the jump", 0 to 1, turns.shown())
        turns.halfOnPairs()
        assertEquals("the jump is there to take again", 5 to 1, turns.shown())
    }

    /** A jump from the left page: I still read it, so its target goes on the right, over a page I skip. */
    @Test
    fun withHalfTurnsAJumpFromTheLeftPageKeepsItInView() {
        val turns = turns(PageJump("ds", from = 2, to = 6))
        turns.startAt(2)
        turns.halfOnPairs()
        assertEquals(2 to 6, turns.shown())
        turns.halfOnPairs()
        assertEquals(6 to 7, turns.shown())
    }

    /** A D.C. from the last page alone: its target goes beside it. */
    @Test
    fun withHalfTurnsAJumpFromTheLastPageAloneGoesBesideIt() {
        val turns = turns(PageJump("dc", from = 4, to = 0))
        turns.startAt(4)
        assertTrue(turns.halfOnPairs(5))
        assertEquals(4 to 0, turns.shown())
        turns.halfOnPairs(5)
        assertEquals(0 to 1, turns.shown())
    }

    /** The tablet turns upright in a half view of two pages: the page I read, the right one, whole. */
    @Test
    fun aHalfViewOfTwoPagesBecomesWholeAtTheRightPage() {
        val turns = turns()
        turns.halfOnPairs()
        turns.whole()
        assertEquals(1 to false, turns.current to turns.half)
    }

    /** After the tablet turned, back does not go to a half view from before. */
    @Test
    fun aTurnOfTheTabletForgetsTheHalfViewBefore() {
        val turns = turns()
        repeat(2) { turns.halfOnPairs() }
        turns.whole()
        assertTrue(turns.back(pages, true))
        assertEquals("the half view before page 3", 1 to 2, turns.current to turns.top)
    }

    /** #95: a jump from the left page also puts its target on the left. A back turn right after it undoes it. */
    @Test
    fun aJumpFromTheLeftPagePutsItsTargetOnTheLeft() {
        val turns = turns(PageJump("ds", from = 4, to = 1))
        turns.onPairs(pages, 2)
        turns.onPairs(pages)
        assertEquals("the segno on the left, with the page after it", 1 to 2, turns.shown())
        assertTrue(turns.back(pages, false, pairs = true))
        assertEquals("undone", 4 to 5, turns.shown())
        turns.onPairs(pages)
        assertEquals("the jump is there to take again", 1 to 2, turns.shown())
        turns.onPairs(pages)
        assertEquals("the pairs go on from there", 3 to 4, turns.shown())
        assertTrue(turns.back(pages, false, pairs = true))
        assertTrue(turns.back(pages, false, pairs = true))
        assertEquals("back by pairs, not undone after another turn", 0 to 1, turns.shown())
    }

    /** #95: with half turns, back right after a jump from the left page undoes it from the half view and when whole. */
    @Test
    fun withHalfTurnsBackRightAfterAJumpFromTheLeftPageUndoesIt() {
        val turns = turns(PageJump("ds", from = 4, to = 1))
        turns.startAt(4)
        turns.halfOnPairs()
        assertEquals(4 to 1, turns.shown())
        assertTrue(turns.back(pages, true, pairs = true))
        assertEquals("undone from the half view", 4 to 5, turns.shown())
        repeat(2) { turns.halfOnPairs() }
        assertEquals(1 to 2, turns.shown())
        assertTrue(turns.back(pages, true, pairs = true))
        assertEquals("undone when whole", 4 to 5, turns.shown())
    }

    /** While I set a jump with two pages, a turn back from a shifted pair (pages 2 and 3) still reaches page 1. */
    @Test
    fun aPlainTurnBackFromAShiftedPairReachesTheFirstPage() {
        val turns = PageTurns(current = 1)
        assertTrue(turns.plain(-2, pages))
        assertEquals(0, turns.current)
        assertFalse(turns.plain(-2, pages))
    }
}
