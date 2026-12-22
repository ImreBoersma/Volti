package nl.imreboersma.volti.render

/** A pixel of the map counts as text above this probability (PaddleOCR's default). */
private const val TEXT_PIXEL = 0.3f

/** A region counts as text when its pixels are this probable on average (PaddleOCR's default). */
private const val TEXT_REGION = 0.6f

/** The model marks the middle of the text. Grow a region by this much of its area over its outline (PaddleOCR's). */
private const val GROW = 1.5f

/** A region thinner than this, in pixels of the map, is a speck. */
private const val MIN_SIDE = 3

/**
 * The text regions in [map], the output of the detection model: one probability for each pixel, [width] by [height].
 * Each region is a set of touching text pixels, grown back to the size of its text, and clipped to the map. Only the
 * [max] regions nearest the top: each one costs a run of the recognition model, and a noisy scan has hundreds.
 */
fun textRegions(map: FloatArray, width: Int, height: Int, max: Int = Int.MAX_VALUE): List<PixelBox> {
    val seen = BooleanArray(map.size)
    val stack = IntArray(map.size)
    val regions = mutableListOf<PixelBox>()
    for (start in map.indices) {
        if (seen[start] || map[start] <= TEXT_PIXEL) continue
        val (box, mean) = fill(map, width, height, start, seen, stack)
        if (mean >= TEXT_REGION && minOf(box.width, box.height) >= MIN_SIDE) regions += grown(box, width, height)
    }
    return regions.sortedBy { it.top }.take(max)
}

/** The model marks the middle of the text: [box] grown back to its letters, inside the map. */
private fun grown(box: PixelBox, width: Int, height: Int): PixelBox {
    val grow = (box.width * box.height * GROW / (2f * (box.width + box.height))).toInt()
    return PixelBox(
        (box.left - grow).coerceAtLeast(0),
        (box.top - grow).coerceAtLeast(0),
        (box.right + grow).coerceAtMost(width),
        (box.bottom + grow).coerceAtMost(height),
    )
}

/** The region of text pixels that touch [start], through their eight neighbours, and its mean probability. */
private fun fill(
    map: FloatArray,
    width: Int,
    height: Int,
    start: Int,
    seen: BooleanArray,
    stack: IntArray,
): Pair<PixelBox, Float> {
    var size = 0
    var sum = 0f
    var (left, top, right, bottom) = listOf(width, height, 0, 0)
    var depth = 0
    stack[depth++] = start
    seen[start] = true
    while (depth > 0) {
        val at = stack[--depth]
        val x = at % width
        val y = at / width
        size++
        sum += map[at]
        left = minOf(left, x)
        top = minOf(top, y)
        right = maxOf(right, x + 1)
        bottom = maxOf(bottom, y + 1)
        for (ny in maxOf(y - 1, 0)..minOf(y + 1, height - 1)) {
            for (nx in maxOf(x - 1, 0)..minOf(x + 1, width - 1)) {
                val next = ny * width + nx
                if (!seen[next] && map[next] > TEXT_PIXEL) {
                    seen[next] = true
                    stack[depth++] = next
                }
            }
        }
    }
    return PixelBox(left, top, right, bottom) to sum / size
}

/**
 * The text in [probabilities], the output of the recognition model: [steps] rows of [classes] probabilities. Class 0
 * is "no letter"; class i is [letters] at i - 1. The same class twice in a row is one letter. Returns the text and
 * how sure the model is of it: the mean probability of its letters (not its spaces), 0 for no letters.
 */
fun decodeText(probabilities: FloatArray, steps: Int, classes: Int, letters: List<String>): Pair<String, Float> {
    val text = StringBuilder()
    var sure = 0f
    var count = 0
    var last = 0
    for (step in 0 until steps) {
        var best = 0
        for (c in 1 until classes) {
            if (probabilities[step * classes + c] > probabilities[step * classes + best]) best = c
        }
        if (best != 0 && best != last && best - 1 < letters.size) {
            text.append(letters[best - 1])
            // A space can be trimmed away: only the letters I see count for how sure it is.
            if (letters[best - 1].isNotBlank()) {
                sure += probabilities[step * classes + best]
                count++
            }
        }
        last = best
    }
    return text.toString().trim() to if (count == 0) 0f else sure / count
}

private const val THIRD = 3

/**
 * Where to cut a block that is two lines found as one: the row with the least ink in its middle third, from the ink in
 * each row, top first. A row from the top of the block.
 */
fun cutRow(inkPerRow: IntArray): Int {
    val third = inkPerRow.size / THIRD
    return (third until inkPerRow.size - third).minBy { inkPerRow[it] }
}
