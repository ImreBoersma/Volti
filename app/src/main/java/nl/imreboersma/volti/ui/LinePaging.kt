package nl.imreboersma.volti.ui

import nl.imreboersma.volti.data.PageArea

/** Line [line] (from 0) of page [page] (from 0). */
data class LineAt(val page: Int, val line: Int)

/**
 * [areas], the lines of a page of [shape] (width over height), with the first one stretched up and the last one down
 * to hold marks that reach over [reach], in widths of the page.
 */
fun holding(areas: List<PageArea>, shape: Float, reach: ClosedFloatingPointRange<Float>?): List<PageArea> {
    if (reach == null) return areas
    val top = (reach.start * shape).coerceIn(0f, 1f)
    val bottom = (reach.endInclusive * shape).coerceIn(0f, 1f)
    return areas.mapIndexed { i, area ->
        area.copy(
            top = if (i == 0) minOf(area.top, top) else area.top,
            bottom = if (i == areas.lastIndex) maxOf(area.bottom, bottom) else area.bottom,
        )
    }
}

/**
 * Which lines of a score make a screen in the system-by-system view. A screen holds the lines that fit, and always at
 * least one. The next screen starts with the last line of this one, so that I keep my place. [room] is how high the
 * screen is and [height] how high a line shows, both in the same unit. [count] is the lines of a page, at least one.
 * A screen ends at a line that [cut]s it: one with a jump that the next turn takes.
 */
class LinePaging(
    private val pageCount: () -> Int,
    private val room: Float,
    private val count: (page: Int) -> Int,
    private val cut: (LineAt) -> Boolean = { false },
    private val height: (LineAt) -> Float,
) {
    fun next(at: LineAt): LineAt? = when {
        at.line + 1 < count(at.page) -> LineAt(at.page, at.line + 1)
        at.page + 1 < pageCount() -> LineAt(at.page + 1, 0)
        else -> null
    }

    fun previous(at: LineAt): LineAt? = when {
        at.line > 0 -> LineAt(at.page, at.line - 1)
        at.page > 0 -> LineAt(at.page - 1, count(at.page - 1) - 1)
        else -> null
    }

    /** The lines of the screen that starts at [start]. */
    fun screen(start: LineAt): List<LineAt> {
        val lines = mutableListOf(start)
        var used = height(start)
        var line = next(start)
        while (line != null && !cut(lines.last())) {
            // To ask for its height can show that its page is not there, and then the count is lower.
            val high = height(line)
            if (used + high > room || line.page >= pageCount()) break
            used += high
            lines += line
            line = next(line)
        }
        return lines
    }

    /** Where the next screen starts, or null when the screen at [start] shows the end of the score. */
    fun forward(start: LineAt) = after(screen(start).last())

    /** Where the screen after one that ends with [last] starts, or null at the end of the score. */
    fun after(last: LineAt): LineAt? {
        val unseen = next(last) ?: return null
        // With the last line again, when a new line then fits below it. Else a page turn would show nothing new.
        return if (unseen in screen(last)) last else unseen
    }

    /** Where the screen before starts: the one that ends with the first line of [start]. Null at the start. */
    fun back(start: LineAt): LineAt? {
        val before = previous(start) ?: return null
        return endingAt(start).takeIf { it != start } ?: before
    }

    /** The first line of the fullest screen that ends with [last]. */
    fun endingAt(last: LineAt): LineAt {
        var first = last
        var used = height(last)
        while (true) {
            val line = previous(first)
            if (line == null || cut(line)) return first
            used += height(line)
            if (used > room) return first
            first = line
        }
    }
}
