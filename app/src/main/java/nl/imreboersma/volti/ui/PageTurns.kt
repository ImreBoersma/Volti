package nl.imreboersma.volti.ui

/** A jump as a turn takes it: from page [from] to page [to], 0-based. */
data class PageJump(val id: String, val from: Int, val to: Int)

/**
 * Where I am in a score, and where a turn takes me: a page forward, or along a jump that I set. A turn takes a jump
 * once per play-through, at the first turn from its page. Then the jump is spent and turns continue as usual. Thus
 * the second time through a D.S. or a repeat, I play on. Spent jumps return when I turn back to the first page, or
 * when I open the score again. They do not return when a D.C. lands there, because that would loop. A back turn
 * right after a jump undoes it. Not thread-safe: the reader keeps it on its PDF thread.
 */
class PageTurns(current: Int = 0, half: Boolean = false, top: Int? = null, spent: Set<String> = emptySet()) {
    /** The page on screen. In a [half] turn, the page in the bottom half. */
    var current = current
        private set

    /** In a half turn, the top half already shows [top]: the next page, or where a jump goes. */
    var half = half
        private set

    var top: Int = top ?: (current + 1)
        private set

    /** Mine, in reading order. Of two jumps on one page, a turn takes the first one first. */
    var jumps: List<PageJump> = emptyList()

    private val spent = spent.toMutableSet()
    val spentJumps: Set<String> get() = spent

    /** The jump that I just took, to undo with a back turn. Null after any other turn. */
    private var undo: Undo? = null

    private class Undo(val page: Int, val half: Boolean, val top: Int, val jump: String)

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
        undo = null
        completed = null
    }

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
        undo = Undo(current, half, top, jump.id)
        spent += jump.id
    }

    /** A turn forward. False at the end of the score (with no jump from there). */
    fun forward(pageCount: Int, halfTurns: Boolean): Boolean {
        if (halfTurns && half) {
            completed = Completed(current, top, undo)
            current = top
            half = false
            top = current + 1
            undo = null
            return true
        }
        val jump = jumpFrom(current, pageCount)
        val next = jump?.to ?: (current + 1)
        if (next !in 0 until pageCount) return false // At the end. Back still finds the half view that I came from.
        completed = null
        if (jump != null) take(jump) else undo = null
        if (halfTurns) {
            half = true
            top = next
        } else {
            current = next
            top = next + 1
        }
        return true
    }

    /** A turn back. False at the start of the score. Right after a jump, back to where I took the jump. */
    fun back(pageCount: Int, halfTurns: Boolean): Boolean {
        if (undoJump()) return true // I can take that jump again. The other jumps stay as they were.
        val moved = backToHalf(halfTurns) || stepBack(pageCount, halfTurns)
        // Back at the first page, whole or in a half view. I can take every jump again.
        if (moved && current == 0) spent.clear()
        return moved
    }

    private fun stepBack(pageCount: Int, halfTurns: Boolean): Boolean {
        when {
            halfTurns && half -> {
                half = false
                top = current + 1
            }

            current > 0 && current - 1 < pageCount -> {
                current -= 1
                half = halfTurns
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
        spent -= it.jump
        undo = null
        completed = null
        return true
    }

    /** A whole page forward or back, past every jump. I use it to find the target of a jump while I set it. */
    fun plain(delta: Int, pageCount: Int): Boolean {
        val next = current + delta
        if (next !in 0 until pageCount) return false
        current = next
        half = false
        top = next + 1
        undo = null
        completed = null
        return true
    }

    /** Pages that a turn from here can show next: forward (two with half turns), and back along a jump just taken. */
    fun ahead(pageCount: Int, halfTurns: Boolean): List<Int> {
        val first = if (half) top else jumpFrom(current, pageCount)?.to ?: (current + 1)
        val second = if (halfTurns) jumpFrom(first, pageCount)?.to ?: (first + 1) else null
        return listOfNotNull(first, second, undo?.page, completed?.page).filter { it in 0 until pageCount }.distinct()
    }
}
