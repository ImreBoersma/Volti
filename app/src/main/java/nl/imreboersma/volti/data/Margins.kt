package nl.imreboersma.volti.data

/** An area of a page, in fractions of its width and height: 0 is the top or left edge, 1 the bottom or right. */
data class PageArea(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    /** The smallest area that holds both. */
    fun union(other: PageArea) =
        PageArea(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))

    companion object {
        val WHOLE = PageArea(0f, 0f, 1f, 1f)
    }
}

/**
 * The area of a page with music on it, from a small render of the whole page ([pixels], ARGB, [width] wide).
 * A pixel is dark when it is at least [contrast] (luminance, 0-255) darker than the paper. The paper is the 90th
 * percentile of the page's brightness (paper on any page that is not 90% ink). This is relative, because thin staff
 * lines become light grey when shrunk for detection, and scanned paper is rarely white.
 * A row or column is content when at least [minDarkShare] of its pixels are dark, so dust and specks do not count.
 * [padding] goes around the content, and no more than [maxCropPerSide] is cut from a side. Thus a title page with
 * one line does not zoom to fill the stand.
 */
fun contentArea(
    pixels: IntArray,
    width: Int,
    height: Int,
    contrast: Int = 30,
    minDarkShare: Float = 0.004f,
    padding: Float = 0.02f,
    maxCropPerSide: Float = 0.15f,
): PageArea {
    val dark = darkPixels(pixels, contrast)
    val rows = IntArray(height)
    val columns = IntArray(width)
    for (y in 0 until height) {
        for (x in 0 until width) {
            if (dark[y * width + x]) {
                rows[y]++
                columns[x]++
            }
        }
    }
    val rowMin = maxOf(1, (width * minDarkShare).toInt())
    val columnMin = maxOf(1, (height * minDarkShare).toInt())
    val top = rows.indexOfFirst { it >= rowMin }
    if (top < 0) return PageArea.WHOLE // Nothing on it: show the page as it is.
    val bottom = rows.indexOfLast { it >= rowMin } + 1
    val left = columns.indexOfFirst { it >= columnMin }.coerceAtLeast(0)
    val right = columns.indexOfLast { it >= columnMin }.let { if (it < 0) width else it + 1 }
    return PageArea(
        left = (left.toFloat() / width - padding).coerceIn(0f, maxCropPerSide),
        top = (top.toFloat() / height - padding).coerceIn(0f, maxCropPerSide),
        right = (right.toFloat() / width + padding).coerceIn(1f - maxCropPerSide, 1f),
        bottom = (bottom.toFloat() / height + padding).coerceIn(1f - maxCropPerSide, 1f),
    )
}

/** Which [pixels] (ARGB) are music: at least [contrast] darker than the paper, as [contentArea] says. */
internal fun darkPixels(pixels: IntArray, contrast: Int): BooleanArray {
    val luminance = IntArray(pixels.size) { i ->
        val c = pixels[i]
        (red(c) * LUMA_RED + green(c) * LUMA_GREEN + blue(c) * LUMA_BLUE) / LUMA_SCALE
    }
    val histogram = IntArray(LEVELS).also { h -> luminance.forEach { h[it]++ } }
    var seen = 0
    val paper = histogram.indices.first {
        seen += histogram[it]
        seen * TENTHS >= luminance.size * PAPER_TENTHS
    }
    return BooleanArray(pixels.size) { luminance[it] < paper - contrast }
}

/**
 * Up to [count] pages spread over a score of [pageCount]: first, last and evenly in between. Their content areas
 * together give one crop for the whole score.
 */
fun samplePages(pageCount: Int, count: Int = 6): List<Int> = if (pageCount <= count) {
    (0 until pageCount).toList()
} else {
    (0 until count).map { it * (pageCount - 1) / (count - 1) }.distinct()
}

/**
 * An area that came over binder, from or to the renderer: a compromised side must not get a page area that is
 * inside out, empty or off the page, or less than [min] of it each way. Anything odd becomes the whole page.
 */
fun checkArea(values: FloatArray?, min: Float = MIN_AREA): PageArea {
    if (values == null || values.size != AREA_VALUES || values.any { it.isNaN() }) return PageArea.WHOLE
    val (left, top, right, bottom) = values
    val fits = left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f
    return if (fits && right - left >= min && bottom - top >= min) {
        PageArea(
            left,
            top,
            right,
            bottom,
        )
    } else {
        PageArea.WHOLE
    }
}

// A page area as four values: left, top, right, bottom.
private const val AREA_VALUES = 4

// The least a page area may be, each way: a tenth of the page. Smaller is no music, but a mistake.
private const val MIN_AREA = 0.1f

/**
 * The least area of a page to render, each way: a hundredth. When I zoom in at the page's edge, a sliver of it can
 * show. Smaller would zoom absurdly.
 */
const val MIN_RENDER_AREA = 0.01f

// The paper is as bright as the brightest nine tenths of the page: what is darker is the music.
private const val TENTHS = 10
private const val PAPER_TENTHS = 9

// An ARGB colour's channels, and the Rec. 601 weights that make a brightness of them.
private const val CHANNEL = 0xff
private const val LEVELS = CHANNEL + 1
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val ALPHA_SHIFT = 24
private const val LUMA_RED = 299
private const val LUMA_GREEN = 587
private const val LUMA_BLUE = 114
private const val LUMA_SCALE = 1000

internal fun red(c: Int) = (c shr RED_SHIFT) and CHANNEL
internal fun green(c: Int) = (c shr GREEN_SHIFT) and CHANNEL
internal fun blue(c: Int) = c and CHANNEL
private fun opaque(r: Int, g: Int, b: Int) = (CHANNEL shl ALPHA_SHIFT) or (r shl RED_SHIFT) or (g shl GREEN_SHIFT) or b

/** What a small render of a page shows: where the music is, and the colour of its paper (RGB, opaque). */
data class PageScan(val area: PageArea, val paper: Int)

/**
 * The colour of a page's paper, from a small render of it ([pixels], ARGB). It is the average of the pixels that are
 * as bright as the paper (its 90th percentile brightness), plus or minus [tolerance]. A yellowed scan gives its yellow.
 */
fun paperColor(pixels: IntArray, tolerance: Int = 6): Int {
    // Rec. 601 luma, in whole levels 0-255.
    fun luminance(c: Int) = (red(c) * LUMA_RED + green(c) * LUMA_GREEN + blue(c) * LUMA_BLUE) / LUMA_SCALE
    val histogram = IntArray(LEVELS).also { h -> pixels.forEach { h[luminance(it)]++ } }
    var seen = 0
    val paper = histogram.indices.first {
        seen += histogram[it]
        seen * TENTHS >= pixels.size * PAPER_TENTHS
    }
    var r = 0L
    var g = 0L
    var b = 0L
    var n = 0L
    for (c in pixels) {
        if (kotlin.math.abs(luminance(c) - paper) <= tolerance) {
            r += red(c)
            g += green(c)
            b += blue(c)
            n++
        }
    }
    return opaque((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
}

/**
 * A page scan that came over binder from the renderer: {left, top, right, bottom, red, green, blue}. The area is
 * checked as [checkArea]. The colour is clamped to 0-255, and is white if it is not there.
 */
fun checkScan(values: FloatArray?): PageScan {
    val area = checkArea(values?.copyOfRange(0, minOf(4, values.size)))
    val rgb = values?.drop(4)?.takeIf { it.size == 3 && it.none(Float::isNaN) }?.map { it.toInt().coerceIn(0, 255) }
    val paper = if (rgb == null) 0xffffffff.toInt() else (0xff shl 24) or (rgb[0] shl 16) or (rgb[1] shl 8) or rgb[2]
    return PageScan(area, paper)
}
