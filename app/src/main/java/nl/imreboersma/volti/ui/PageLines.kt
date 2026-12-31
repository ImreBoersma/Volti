package nl.imreboersma.volti.ui

import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.data.MIN_RENDER_AREA
import nl.imreboersma.volti.data.PageArea
import nl.imreboersma.volti.data.PageNotThereException
import nl.imreboersma.volti.data.PixelSize
import nl.imreboersma.volti.data.ScoreDocument
import nl.imreboersma.volti.data.staffLines

/**
 * The lines of the pages of the open score, found once each, with the borders that I put and the marks that reach past
 * them. [crop] is the crop of the score. A page that does not render goes into [broken], or to [notThere]. Only the PDF
 * thread uses this.
 */
internal class ScoreLines(
    private val uri: String,
    private val crop: () -> PageArea,
    private val broken: MutableSet<Int>,
    private val notThere: (ScoreDocument, Int, Exception) -> Unit,
) {
    private val pages = mutableMapOf<Int, PageLines>()

    /** Where I put the borders between the lines, per page. */
    var borders = emptyMap<Int, List<Float>>()
        set(value) {
            field = value
            pages.forEach { (page, lines) -> lines.correct(value[page], crop()) }
        }

    /** How far up and down my marks reach, per page, in widths of the page. */
    var reach = emptyMap<Int, ClosedFloatingPointRange<Float>>()

    /** The lines of page [index]. A page without lines, or one that does not render, is one line: the whole page. */
    @Suppress("TooGenericExceptionCaught") // Untrusted PDFs. Whatever the renderer throws, the page shows as it is.
    fun of(doc: ScoreDocument, index: Int): PageLines = pages.getOrPut(index) {
        val found = try {
            findLines(doc, index, crop())
        } catch (e: PageNotThereException) {
            notThere(doc, index, e)
            PageLines(listOf(crop()), BROKEN_PAGE_SHAPE)
        } catch (e: Exception) {
            Diagnostics.w("Can't render page ${index + 1} of $uri", e)
            broken += index
            PageLines(listOf(crop()), BROKEN_PAGE_SHAPE)
        }
        found.apply { correct(borders[index], crop()) }
    }

    /** What line [at] of a page that Volti already examined shows. */
    fun areaOf(at: LineAt): PageArea? {
        val page = pages[at.page] ?: return null
        return holding(page.areas, page.shape, reach[at.page]).getOrNull(at.line)
    }

    /** The line of page [page] that is [at] widths of the page down. */
    fun lineOf(doc: ScoreDocument, page: Int, at: Float): LineAt {
        val lines = of(doc, page)
        val down = at * lines.shape
        val line = lines.areas.indices.firstOrNull { down < checkNotNull(areaOf(LineAt(page, it))).bottom }
        return LineAt(page, line ?: lines.areas.lastIndex)
    }
}

/** The long side of the render of a page in which Volti looks for its lines. */
private const val LINES_DETECT_SIZE = 1200

/** The shape of a page in portrait, A4: for a page that does not render. */
internal const val BROKEN_PAGE_SHAPE = 210f / 297f

/** The lines that Volti [found] on a page, and the shape of the page (width over height). */
internal class PageLines(private val found: List<PageArea>, val shape: Float) {
    /** The lines that show: as found, or between the borders that I put. */
    var areas = found
        private set

    /** [borders]: how far down the page each is. Null: as found. None: one line, [whole]. */
    fun correct(borders: List<Float>?, whole: PageArea) {
        areas = if (borders == null) {
            found
        } else {
            borders.zipWithNext { top, bottom -> PageArea(whole.left, top, whole.right, bottom) }
                .filter { it.bottom - it.top >= MIN_RENDER_AREA }
                .ifEmpty { listOf(whole) }
        }
    }

    /** The borders of the lines that show, from the top of the first to the bottom of the last. */
    val edges get() = areas.map { it.top } + areas.last().bottom
}

/**
 * The lines of page [index], each as wide as [crop]. A page without lines is one line: [crop]. Throws as the renderer
 * does.
 */
internal fun findLines(doc: ScoreDocument, index: Int, crop: PageArea): PageLines {
    val bitmap = doc.renderPage(index, PixelSize(LINES_DETECT_SIZE, LINES_DETECT_SIZE))
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    val lines = staffLines(pixels, bitmap.width, bitmap.height)
        .filter { it.bottom - it.top >= MIN_RENDER_AREA }
        .map { it.copy(left = crop.left, right = crop.right) }
    return PageLines(lines.ifEmpty { listOf(crop) }, bitmap.width.toFloat() / bitmap.height)
        .also { bitmap.recycle() }
}
