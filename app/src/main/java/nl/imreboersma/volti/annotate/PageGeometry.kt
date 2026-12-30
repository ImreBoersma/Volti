package nl.imreboersma.volti.annotate

import nl.imreboersma.volti.data.PageArea
import nl.imreboersma.volti.ui.fitted

/** Annotations live in page units: the page is [PAGE_WIDTH] wide, and as high as its shape makes it. */
const val PAGE_WIDTH = 1000f

/** A point, in screen pixels or page units. */
data class Point(val x: Float, val y: Float)

/**
 * Where a page sits on screen: [area] of the page (its margin crop) is shown as a bitmap of [bitmapWidth] x
 * [bitmapHeight] pixels, fitted and centred in a box of [boxWidth] x [boxHeight] at [boxLeft], [boxTop] (the place of
 * one of two pages side by side), then enlarged [zoom] times and moved by [panX], [panY] when I annotate. It is the
 * one place that changes screen pixels into page units and back, so a crop change, a half turn or a zoom never moves
 * an annotation.
 */
data class PageGeometry(
    val area: PageArea,
    val bitmapWidth: Int,
    val bitmapHeight: Int,
    val boxWidth: Float,
    val boxHeight: Float,
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val boxLeft: Float = 0f,
    val boxTop: Float = 0f,
    /** For a line of a page: width over height of the whole page. The bitmap of a thin line is not exact enough. */
    val shape: Float? = null,
) {
    /** On screen, the bitmap is fitted in the box as the reader draws it. */
    private val shown = fitted(bitmapWidth, bitmapHeight, boxWidth, boxHeight)
    private val left = boxLeft + shown.left
    private val top = boxTop + shown.top

    /** Screen pixels per page unit at the whole page: the bitmap shows the area's width of the page across its own width. */
    private val fitScale: Float = shown.width / ((area.right - area.left) * PAGE_WIDTH)

    /** Screen pixels per page unit, as shown now. */
    val scale: Float = fitScale * zoom

    /** The page's top-left corner on screen; it may be off-screen when the margins are cropped. */
    private val originX = (left - area.left * PAGE_WIDTH * fitScale) * zoom + panX
    private val originY = (top - area.top * pageHeight * fitScale) * zoom + panY

    /** The page's height in page units, from the shape of the bitmap and of the area it shows. */
    val pageHeight: Float
        get() = shape?.let { PAGE_WIDTH / it }
            ?: (PAGE_WIDTH * (bitmapHeight / (area.bottom - area.top)) / (bitmapWidth / (area.right - area.left)))

    /** Whether [screen] is on the page as it shows: the part that the crop leaves, not the surround beside it. */
    fun shows(screen: Point) = screen.x in topLeft.x..bottomRight.x && screen.y in topLeft.y..bottomRight.y

    /** The corners of what shows, on screen. */
    val topLeft get() = Point(left * zoom + panX, top * zoom + panY)
    val bottomRight get() = Point((left + shown.width) * zoom + panX, (top + shown.height) * zoom + panY)

    fun toPage(screen: Point) = Point((screen.x - originX) / scale, (screen.y - originY) / scale)

    fun toScreen(page: Point) = Point(originX + page.x * scale, originY + page.y * scale)

    /** The same, as the six numbers of an affine matrix (scale x, skew x, translate x, skew y, scale y, translate y). */
    fun pageToScreenValues() = floatArrayOf(scale, 0f, originX, 0f, scale, originY)
}
