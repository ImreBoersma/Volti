package nl.imreboersma.volti.ui

/** A jump as a turn takes it: from page [from] to page [to], 0-based. */
data class PageJump(val id: String, val from: Int, val to: Int)

/**
 * Where I am in a score, and where a turn takes me: a page on, or along a jump I set. A jump is taken once per
 * play-through, the first turn from its page; then it is spent and turns go on as usual, so the second time through a
 * D.S. or a repeat plays on. Spent jumps come back when I turn back to the first page (not when a D.C. lands there: that
 * would loop), or when the score is opened again. A back turn right after a jump undoes it. Not thread-safe: the
 * reader keeps it on its PDF thread.
 */
class PageTurns(current: Int = 0, half: Boolean = false, top: Int? = null, spent: Set<String> = emptySet()) {
    /** The page on screen; in a [half] turn, the one in the bottom half. */
    var current = current
        private set

    /** In a half turn, the top half already shows [top]: the next page, or where a jump goes. */
    var half = half
        private set

    var top: Int = top ?: (current + 1)
        private set

    /** Mine, in reading order: of two on one page, the first is taken first. */
    var jumps: List<PageJump> = emptyList()

    private val spent = spent.toMutableSet()
    val spentJumps: Set<String> get() = spent

    /** The jump just taken, to undo with a back turn; null after any other turn. */
    private var undo: Undo? = null

    private class Undo(val page: Int, val half: Boolean, val top: Int, val jump: String)

    /** With half turns, the half view the last turn completed: back shows it again, and from there undoes its jump. */
    private var completed: Completed? = null

    private class Completed(val page: Int, val top: Int, val undo: Undo?)

    /** A score opened at [page] (its end, or where I was): whole, not in a half turn. */
    fun startAt(page: Int) {
        current = page
        half = false
        top = page + 1
        undo = null
        completed = null
    }

    /** Every jump as taken: come back to from the score after this one, a turn on goes there, not round again. */
    fun spendAll() {
        spent += jumps.map { it.id }
    }

    /**
     * The first jump from [page] I haven't taken yet, within the score. Not one to the same page (a repeat within it):
     * there is nothing to turn to.
     */
    private fun jumpFrom(page: Int, pageCount: Int) =
        jumps.firstOrNull { it.from == page && it.to != page && it.id !in spent && it.to in 0 until pageCount }

    private fun take(jump: PageJump) {
        undo = Undo(current, half, top, jump.id)
        spent += jump.id
    }

    /** A turn on: false at the score's end (and no jump from there). */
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
        if (next !in 0 until pageCount) return false // At the end: back still finds the half view I came from.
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

    /** A turn back: false at the score's start. Right after a jump, back to where it was taken. */
    fun back(pageCount: Int, halfTurns: Boolean): Boolean {
        if (undoJump()) return true // That jump to take again, the others as they were.
        val moved = backToHalf(halfTurns) || stepBack(pageCount, halfTurns)
        // Back at the first page, whole or in a half view: every jump is there to take again.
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

    /** With half turns, from a whole page back to the half view before it, as it was: also after a jump. */
    private fun backToHalf(halfTurns: Boolean): Boolean {
        val it = completed?.takeIf { halfTurns && !half } ?: return false
        current = it.page
        half = true
        top = it.top
        undo = it.undo
        completed = null
        return true
    }

    /** Back to where the jump just taken was, the jump there to take again; false if the last turn was no jump. */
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

    /** A whole page on or back, past every jump: looking for where one goes, while I set it. */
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

    /** Pages a turn from here can show next: on (with half turns, two on), and back along a jump just taken. */
    fun ahead(pageCount: Int, halfTurns: Boolean): List<Int> {
        val first = if (half) top else jumpFrom(current, pageCount)?.to ?: (current + 1)
        val second = if (halfTurns) jumpFrom(first, pageCount)?.to ?: (first + 1) else null
        return listOfNotNull(first, second, undo?.page, completed?.page).filter { it in 0 until pageCount }.distinct()
    }
}
