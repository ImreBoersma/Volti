package nl.imreboersma.volti.ui

/**
 * A jump as a turn takes it: from page [from] to page [to], 0-based. [fromAt] and [toAt] are how far down the page each
 * end is, in widths of the page: the view of the lines needs the line.
 */
data class PageJump(val id: String, val from: Int, val to: Int, val fromAt: Float = 0f, val toAt: Float = 0f)

/**
 * Where I am in a score, and where a turn takes me: a page forward, or along a jump that I set. A turn takes a jump
 * once per play-through, at the first turn from its page. Then the jump is spent and turns continue as usual. Thus
 * the second time through a D.S. or a repeat, I play on. Spent jumps return when I turn back to the first page, or
 * when I open the score again. They do not return when a D.C. lands there, because that would loop. A back turn
 * right after a jump undoes it. Not thread-safe: the reader keeps it on its PDF thread.
 */
class PageTurns(
    current: Int = 0,
    half: Boolean = false,
    top: Int? = null,
    spent: Set<String> = emptySet(),
    reading: Int? = null,
) {
    /** The page on screen. In a [half] turn, the page in the bottom half. */
    var current = current
        private set

    /** In a half turn, the top half already shows [top]: the next page, or where a jump goes. */
    var half = half
        private set

    var top: Int = top ?: (current + 1)
        private set

    /**
     * In a half turn, the page that I still read: on one page, [current]. With two pages, the right page, or the left
     * page when a jump goes from it or nothing is beside it. The next page goes on the other side.
     */
    var reading: Int = reading ?: current
        private set

    /** Mine, in reading order. Of two jumps on one page, a turn takes the first one first. */
    var jumps: List<PageJump> = emptyList()

    private val spent = spent.toMutableSet()
    val spentJumps: Set<String> get() = spent

    /** The jump that I just took, to undo with a back turn. Null after any other turn. */
    private var undo: Undo? = null

    private class Undo(val page: Int, val half: Boolean, val top: Int, val reading: Int, val jump: String)

    /**
     * With half turns, the half view that the last turn completed. Back shows it again. From there, the next Back
     * undoes its jump.
     */
    private var completed: Completed? = null

    private class Completed(val page: Int, val top: Int, val undo: Undo?)

    /** I open a score at [page] (its end, or where I was). The page is whole, not in a half turn. */
    fun startAt(page: Int) {
        current = page
        half = false
        top = page + 1
        reading = page
        undo = null
        completed = null
    }

    /**
     * The tablet turned between one page and two. A half view becomes whole at the page I read. A jump that the half
     * view took is taken back: the next turn takes it. Back does not go to a half view from before.
     */
    fun whole() {
        completed = null
        if (!half) return
        val page = reading
        undoJump()
        startAt(page)
    }

    /** The view of the lines takes its jumps itself (by line), and keeps which are taken here, for both views. */
    fun spend(id: String) {
        spent += id
    }

    fun unspend(id: String) {
        spent -= id
    }

    fun unspendAll() = spent.clear()

    /** Every jump as taken. When I return here from the next score, a turn forward goes there, not round again. */
    fun spendAll() {
        spent += jumps.map { it.id }
    }

    /**
     * The first jump from [page] that I have not taken yet, within the score. Not a jump to the same page (a repeat
     * within it), because there is nothing to turn to.
     */
    private fun jumpFrom(page: Int, pageCount: Int) =
        jumps.firstOrNull { it.from == page && it.to != page && it.id !in spent && it.to in 0 until pageCount }

    private fun take(jump: PageJump) {
        undo = Undo(current, half, top, reading, jump.id)
        spent += jump.id
    }

    /**
     * The jump a turn from here takes: from this page, or with two [pairs] showing, from either page. Its target then
     * shows on the left. Not a jump to a page that already shows beside it (a repeat from the right page to the left
     * one): I play it in view, and the turn goes on.
     */
    private fun jumpFromShown(pageCount: Int, pairs: Boolean): PageJump? {
        if (!pairs) return jumpFrom(current, pageCount)
        val shown = current..current + 1
        return shown.firstNotNullOfOrNull { page ->
            jumps.firstOrNull { it.from == page && it.to !in shown && it.id !in spent && it.to in 0 until pageCount }
        }
    }

    /**
     * A turn forward: a page, or with two [pairs] showing, two pages. False at the end of the score (with no jump from
     * there).
     */
    fun forward(pageCount: Int, halfTurns: Boolean, pairs: Boolean = false): Boolean {
        if (halfTurns && half) {
            completed = Completed(current, top, undo)
            current = top
            half = false
            top = current + 1
            undo = null
            return true
        }
        val jump = jumpFromShown(pageCount, pairs)
        val next = jump?.to ?: (current + if (pairs) 2 else 1)
        if (next !in 0 until pageCount) return false // At the end. Back still finds the half view that I came from.
        completed = null
        if (jump != null) take(jump) else undo = null
        if (halfTurns) {
            half = true
            top = next
            // With two pages, I read the right page, unless the jump goes from the left one or nothing is beside it.
            reading = if (pairs && jump?.from != current && current + 1 < pageCount) current + 1 else current
        } else {
            current = next
            top = next + 1
        }
        return true
    }

    /**
     * A turn back: a page, or with two [pairs] showing, two pages. False at the start of the score. Right after a jump,
     * back to where I took the jump. With two pages, back always shows the whole pair before, never a half view: back
     * is for finding my place again.
     */
    fun back(pageCount: Int, halfTurns: Boolean, pairs: Boolean = false): Boolean {
        if (pairs) {
            // Right after the pair of a jump became whole, back undoes the jump, as without half turns.
            completed?.undo?.let { undo = it }
            completed = null
        }
        if (undoJump()) return true // I can take that jump again. The other jumps stay as they were.
        val halfBack = halfTurns && !pairs
        val moved = backToHalf(halfBack) || stepBack(pageCount, halfTurns, halfBack, if (pairs) 2 else 1)
        // Back at the first page, whole or in a half view. I can take every jump again.
        if (moved && current == 0) spent.clear()
        return moved
    }

    private fun stepBack(pageCount: Int, halfTurns: Boolean, halfBack: Boolean, step: Int): Boolean {
        when {
            halfTurns && half -> {
                half = false
                top = current + 1
            }

            current > 0 && current - 1 < pageCount -> {
                // When a jump started the pairs on page 2, 4…, back from pages 2 and 3 stops at page 1.
                current = (current - step).coerceAtLeast(0)
                half = halfBack
                top = current + 1
            }

            else -> return false
        }
        return true
    }

    /** With half turns, from a whole page back to the half view before it, as it was. This also works after a jump. */
    private fun backToHalf(halfTurns: Boolean): Boolean {
        val it = completed?.takeIf { halfTurns && !half } ?: return false
        current = it.page
        half = true
        top = it.top
        undo = it.undo
        completed = null
        return true
    }

    /** Back to where I just took the jump, so I can take it again. False if the last turn was not a jump. */
    private fun undoJump(): Boolean {
        val it = undo ?: return false
        current = it.page
        half = it.half
        top = it.top
        reading = it.reading
        spent -= it.jump
        undo = null
        completed = null
        return true
    }

    /** A whole page forward or back, past every jump. I use it to find the target of a jump while I set it. */
    fun plain(delta: Int, pageCount: Int): Boolean {
        // When a jump started the pairs on page 2, 4…, back from pages 2 and 3 stops at page 1, as [back] does.
        val next = if (delta < 0 && current > 0) (current + delta).coerceAtLeast(0) else current + delta
        if (next !in 0 until pageCount) return false
        current = next
        half = false
        top = next + 1
        undo = null
        completed = null
        return true
    }

    /**
     * Pages that a turn from here can show next: forward (two with half turns on one page), and back along a jump just
     * taken. With two [pairs] showing, each of these with the page beside it.
     */
    fun ahead(pageCount: Int, halfTurns: Boolean, pairs: Boolean = false): List<Int> {
        val first = if (half) top else jumpFromShown(pageCount, pairs)?.to ?: (current + if (pairs) 2 else 1)
        // With two pages, the half view and the whole pair after it show the same two pages.
        val second = if (halfTurns && !pairs) jumpFrom(first, pageCount)?.to ?: (first + 1) else null
        return listOfNotNull(first, second, undo?.page, completed?.page)
            .flatMap { if (pairs) listOf(it, it + 1) else listOf(it) }
            .filter { it in 0 until pageCount }.distinct()
    }
}
