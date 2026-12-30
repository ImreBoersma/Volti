package nl.imreboersma.volti.annotate

/**
 * How high and how low my marks reach on each page, in widths of the page from its top. The system-by-system view
 * stretches the first and the last line of a page to hold them, so that nothing I wrote goes missing.
 */
fun markReach(
    strokes: Map<Int, List<List<Point>>>,
    symbols: List<AnnotationSymbol>,
    jumps: List<AnnotationJump>,
): Map<Int, ClosedFloatingPointRange<Float>> {
    val top = mutableMapOf<Int, Float>()
    val bottom = mutableMapOf<Int, Float>()

    fun add(page: Int, y: Float) {
        top[page] = minOf(y, top[page] ?: y)
        bottom[page] = maxOf(y, bottom[page] ?: y)
    }
    strokes.forEach { (page, list) -> list.forEach { points -> points.forEach { add(page, it.y) } } }
    symbols.forEach { add(it.page, it.y) }
    jumps.forEach {
        add(it.fromPage, it.fromY)
        add(it.toPage, it.toY)
    }
    // Half a symbol around each mark: the size of a mark, and more than the width of a pen.
    return top.mapValues { (page, y) ->
        (y - SYMBOL_SIZE / 2) / PAGE_WIDTH..(bottom.getValue(page) + SYMBOL_SIZE / 2) / PAGE_WIDTH
    }
}
