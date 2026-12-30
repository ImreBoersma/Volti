package nl.imreboersma.volti.ui

/**
 * The jumps in the view of the lines: each goes from its line, once, and Back right after it returns, as on a page (see
 * [PageTurns], which keeps what is taken for both views). [lineOf] gives the line of a place on a page.
 */
class LineJumps(private val turns: PageTurns, private val lineOf: (page: Int, at: Float) -> LineAt) {
    /** The screen that I took the jump from that I just took, to undo with Back. */
    private var from: Pair<LineAt, String>? = null

    /** Where Back goes right after a jump, or null. */
    val returnsTo get() = from?.first

    /** The jump that a turn takes from line [line], if I did not take it yet. Not one to the same line. */
    fun at(line: LineAt, pageCount: Int) = turns.jumps
        .filter { it.from == line.page && it.to in 0 until pageCount && it.id !in turns.spentJumps }
        .firstOrNull { lineOf(it.from, it.fromAt) == line && target(it) != line }

    /** Where [jump] goes. */
    fun target(jump: PageJump) = lineOf(jump.to, jump.toAt)

    /** Another view, or a place that I did not turn to: Back does not return along a jump. */
    fun forget() {
        from = null
    }

    /**
     * Where a turn from the screen with the lines [shown] goes: along the jump from its last line, or a screenful on or
     * back. Null at an end of the score. From the lines on screen: a jump that I erased while I annotate must not make
     * a turn pass lines that I did not see.
     */
    fun turn(paging: LinePaging, shown: List<LineAt>, forward: Boolean, pageCount: Int): LineAt? {
        val undo = from
        forget()
        val start = shown.first()
        val jump = if (forward) at(shown.last(), pageCount) else null
        return when {
            jump != null -> target(jump).also {
                turns.spend(jump.id)
                from = start to jump.id
            }

            forward -> paging.after(shown.last())

            undo != null -> undo.first.also { turns.unspend(undo.second) }

            // Back at the first line: I can take every jump again.
            else -> paging.back(start).also { if (it == LineAt(0, 0)) turns.unspendAll() }
        }
    }
}
