package nl.imreboersma.volti.data

/**
 * The lines of music on a page, top to bottom, from a render of the whole page ([pixels], ARGB, [width] wide, about
 * 1200 on its long side). A line is one staff with what is written around it, over the width of the page. The border
 * between two lines is where the page is emptiest between their staves. Empty when the page has no staff.
 */
fun staffLines(pixels: IntArray, width: Int, height: Int): List<PageArea> {
    val scan = darkPixels(pixels, CONTRAST)
    // The page straightened: a column moves up or down by its share of the tilt. The borders are level again at the
    // middle of the page.
    val tilt = tilt(scan, width, height)
    val dark = BooleanArray(scan.size) { i ->
        val x = i % width
        val y = i / width + tilt * x / width
        y in 0 until height && scan[y * width + x]
    }
    val rows = IntArray(height) { y -> (0 until width).count { dark[y * width + it] } }
    val staves = staves(staffLineRows(dark, width, height))
    if (staves.isEmpty()) return emptyList()
    // The outer edges hold all the music of the page as it lies, tilted or not. A speck is no music, as for the crop.
    val least = maxOf(1, (width * MIN_DARK).toInt())
    val music = BooleanArray(height) { y -> (0 until width).count { scan[y * width + it] } >= least }
    val top = music.indexOfFirst { it }
    val bottom = music.indexOfLast { it } + 1
    val borders = staves.zipWithNext { above, below -> emptiest(rows, above.last + 1, below.first) }
    val edges = listOf(top) + borders.map { it + tilt / 2 } + bottom
    return edges.zipWithNext { from, to -> PageArea(0f, from.toFloat() / height, 1f, to.toFloat() / height) }
}

/**
 * How many rows lower the right edge of the page is than the left, as a scan that lay askew: the tilt at which the
 * dark pixels gather in the fewest rows. A tilt of a single row in 200 columns already hides a thin staff line.
 */
private fun tilt(dark: BooleanArray, width: Int, height: Int): Int {
    val most = width / MOST_TILT
    // Level first: a tie, as on an empty page, keeps the page as it is.
    return (0..most).flatMap { listOf(it, -it) }.maxBy { tilt ->
        val rows = IntArray(height)
        for (x in 0 until width step TILT_STEP) {
            val shift = tilt * x / width
            for (y in 0 until height) if (y + shift in 0 until height && dark[(y + shift) * width + x]) rows[y]++
        }
        rows.sumOf { it.toLong() * it }
    }
}

/**
 * The rows with a line of a staff: the middle of each. The page is read in narrow strips, so that the line of a scan
 * that is a little skewed still fills a strip. A row counts when it fills enough strips. A short line of a staff, at
 * the end of a piece, counts too.
 */
private fun staffLineRows(dark: BooleanArray, width: Int, height: Int): List<Int> {
    val strip = width / STRIPS

    // With the row below: a thin line of a tilted scan breaks up over two rows.
    fun isDark(x: Int, y: Int) = dark[y * width + x] || (y + 1 < height && dark[(y + 1) * width + x])
    fun filled(y: Int, i: Int) = (i * strip until (i + 1) * strip).count { isDark(it, y) } >= strip * FILLED
    val isLine = BooleanArray(height) { y -> (0 until STRIPS).count { filled(y, it) } >= STRIPS_OF_A_LINE }
    val lines = mutableListOf<Int>()
    var from = -1
    for (y in 0..height) {
        val line = y < height && isLine[y]
        if (line && from < 0) from = y
        if (!line && from >= 0) {
            lines += (from + y - 1) / 2
            from = -1
        }
    }
    return lines
}

/**
 * The staves in [lines], each as its first to its last row. Lines belong to one staff when they are as close as lines
 * of a staff are on this page: most gaps between two lines are such a gap. A group of less than 4 lines is not a
 * staff, but a long slur or the bar of a rest.
 */
private fun staves(lines: List<Int>): List<IntRange> {
    if (lines.size < LINES_OF_A_STAFF) return emptyList()
    val gaps = lines.zipWithNext { a, b -> b - a }.sorted()
    val spacing = gaps[gaps.size / 2]
    val groups = mutableListOf(mutableListOf(lines.first()))
    for (line in lines.drop(1)) {
        if (line - groups.last().last() > spacing * SAME_STAFF) groups.add(mutableListOf())
        groups.last() += line
    }
    return groups.filter { it.size >= LINES_OF_A_STAFF }.map { it.first()..it.last() }
}

/** The middle of the longest run of the emptiest rows from [from] to before [to]. */
private fun emptiest(rows: IntArray, from: Int, to: Int): Int {
    val least = (from until to).minOf { rows[it] }
    var best = from..from
    var start = -1
    for (y in from..to) {
        val empty = y < to && rows[y] <= least
        if (empty && start < 0) start = y
        if (!empty && start >= 0) {
            if (y - start > best.last - best.first + 1 || best == from..from) best = start until y
            start = -1
        }
    }
    return (best.first + best.last) / 2
}

// How much darker than the paper a pixel of the music is, as for the crop (contentArea).
private const val CONTRAST = 30

private const val STRIPS = 16

// The tilt that is looked for: at most one row in this many columns (about 2.8 degrees), on every few columns.
private const val MOST_TILT = 20
private const val TILT_STEP = 3
private const val FILLED = 0.9f
private const val STRIPS_OF_A_LINE = 4
private const val LINES_OF_A_STAFF = 4

// As contentArea: a row with less dark than this share of the width is a speck.
private const val MIN_DARK = 0.004f

// A gap up to this many times the usual gap between two lines is still inside one staff.
private const val SAME_STAFF = 2.5f
