package nl.imreboersma.volti.render

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.RenderParams
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import androidx.annotation.RequiresExtension
import androidx.core.graphics.createBitmap
import nl.imreboersma.volti.data.MAX_LINE_LENGTH
import nl.imreboersma.volti.data.MAX_TEXT_LINES
import nl.imreboersma.volti.data.PageArea
import nl.imreboersma.volti.data.PageNotThereException
import nl.imreboersma.volti.data.PageScan
import nl.imreboersma.volti.data.PasswordProtectedException
import nl.imreboersma.volti.data.PixelSize
import nl.imreboersma.volti.data.ScoreDocument
import nl.imreboersma.volti.data.TextLine
import nl.imreboersma.volti.data.contentArea
import nl.imreboersma.volti.data.fitInside
import nl.imreboersma.volti.data.paperColor
import java.io.Closeable
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.roundToInt

/**
 * Opens [fd] and takes ownership of it, in this process. Only PdfRenderService calls it, in its isolated process. On
 * Android 14, this uses [PdfRendererPreV] when it is available. It lives in the MediaProvider module, which Google Play
 * keeps patched. The platform [PdfRenderer] on Android 14 uses the system PDFium, which only firmware updates patch.
 * From Android 15, the platform class comes from that same module.
 */
fun openPdf(fd: ParcelFileDescriptor): ScoreDocument {
    val doc = openRenderer(fd)
    if (doc.pageCount == 0) {
        doc.close()
        throw IOException("No pages")
    }
    return doc
}

/** The S extension level that brought [PdfRendererPreV] to Android 13 and 14. */
private const val PDF_RENDERER_PRE_V_EXTENSION = 13

/** The renderer for [fd]. If the renderer cannot open it, this closes the descriptor again. */
@Suppress("TooGenericExceptionCaught") // Clean-up, then rethrow. The caller still gets what went wrong.
private fun openRenderer(fd: ParcelFileDescriptor): ScoreDocument = try {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM &&
        SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= PDF_RENDERER_PRE_V_EXTENSION
    ) {
        PreVDocument(PdfRendererPreV(fd))
    } else {
        PlatformDocument(PdfRenderer(fd))
    }
} catch (e: SecurityException) {
    fd.close()
    throw PasswordProtectedException(e)
} catch (e: Exception) {
    fd.close()
    throw e
}

private fun blankBitmap(size: PixelSize, reuse: Bitmap?): Bitmap {
    val bitmap = reuse?.takeIf { it.isMutable && it.width == size.width && it.height == size.height }
        ?: createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    return bitmap.apply { eraseColor(Color.WHITE) }
}

/** One open page of either renderer, with what the crop needs. */
private interface OpenPage {
    val width: Int
    val height: Int

    /** Draws the page into [bitmap]; [transform] maps page points to bitmap pixels, null scales it to fit. */
    fun render(bitmap: Bitmap, transform: Matrix?)

    /** The text of the page, line by line, in page points. */
    fun text(): List<TextLine>
}

/**
 * The lines of [all], the text of a page, each with its place. The renderer gives the text without places, so each
 * line is found again with [search]: the match that starts where the line starts, else its first match. Each text is
 * searched once, and only lines of 3 letters or more: a short line matches everywhere on a page full of text.
 */
private fun linesOf(all: String, width: Int, height: Int, search: (String) -> List<Pair<Int, RectF>>): List<TextLine> {
    val lines = Regex("""[^\r\n]+""").findAll(all)
        .filter { line -> line.value.length <= MAX_LINE_LENGTH && line.value.count(Char::isLetter) >= 3 }
        .take(MAX_TEXT_LINES).toList()
    val found = lines.map { it.value }.distinct().associateWith(search)
    return lines.mapNotNull { line ->
        val matches = found.getValue(line.value)
        val box = (matches.firstOrNull { it.first == line.range.first } ?: matches.firstOrNull())?.second
        box?.let { TextLine(line.value, it.left / width, it.top / height, it.height() / height, it.width() / width) }
    }
}

/**
 * The page from [open]. A page that PDFium cannot load is not there. Some builds say so in this way, and others open it
 * with no size. This check is only where a page opens. A page that fails to draw is a broken page, not a missing one.
 */
private inline fun <P> opened(open: () -> P): P = try {
    open()
} catch (e: IllegalStateException) {
    throw PageNotThereException(e)
}

/** The render code that both renderers share. They differ only in how they open and draw a page. */
private abstract class PdfiumDocument : ScoreDocument {
    protected abstract fun <T> withPage(index: Int, block: (OpenPage) -> T): T

    override fun scanPage(index: Int): PageScan = withPage(index, ::scan)

    override fun pageText(index: Int): List<TextLine> = withPage(index) { it.text() }

    override fun renderPage(index: Int, max: PixelSize, reuse: Bitmap?, area: PageArea): Bitmap = withPage(
        index,
    ) { page ->
        val cropWidth = page.width * (area.right - area.left)
        val cropHeight = page.height * (area.bottom - area.top)
        require(cropWidth > 0 && cropHeight > 0) { "Nothing of the page to render: $area" }
        require(max.width > 0 && max.height > 0) { "No room to render: $max" }
        // Fitted in exact numbers, at the scale of the side that limits it. A small area at a large size (zoomed in)
        // keeps its exact shape. Thus the render aligns with the page and the marks to the pixel.
        val scale = minOf(max.width / cropWidth, max.height / cropHeight)
        val size = PixelSize(
            (cropWidth * scale).roundToInt().coerceIn(1, max.width),
            (cropHeight * scale).roundToInt().coerceIn(1, max.height),
        )
        blankBitmap(size, reuse).also { bitmap ->
            page.render(
                bitmap,
                Matrix().apply {
                    setScale(scale, scale)
                    preTranslate(-page.width * area.left, -page.height * area.top)
                },
            )
        }
    }

    /** A small render of the whole page, scanned for content and paper colour. */
    private fun scan(page: OpenPage): PageScan {
        val small = fitInside(page.width, page.height, PixelSize(DETECT_SIZE, DETECT_SIZE))
        val bitmap = blankBitmap(small, null)
        page.render(bitmap, null)
        val pixels = IntArray(small.width * small.height)
        bitmap.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        bitmap.recycle()
        return PageScan(contentArea(pixels, small.width, small.height), paperColor(pixels))
    }

    private companion object {
        /** Big enough that a thin staff line keeps some contrast, small enough to cost a few ms. */
        const val DETECT_SIZE = 400
    }
}

private class PlatformDocument(private val renderer: PdfRenderer) : PdfiumDocument() {
    override val pageCount get() = renderer.pageCount

    override fun <T> withPage(index: Int, block: (OpenPage) -> T): T = opened { renderer.openPage(index) }.use { page ->
        // Not there. PDFium believes the count of the page tree, and opens the pages that it does not have with no
        // size.
        if (page.width <= 0 || page.height <= 0) throw PageNotThereException()
        block(object : OpenPage {
            override val width = page.width
            override val height = page.height
            override fun render(bitmap: Bitmap, transform: Matrix?) =
                page.render(bitmap, null, transform, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

            // Android 14 without the update of PdfRendererPreV has no text: the part then has only its file name.
            override fun text(): List<TextLine> = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                emptyList()
            } else {
                linesOf(page.textContents.joinToString("\n") { it.text }, width, height) { line ->
                    page.searchText(
                        line,
                    ).mapNotNull { m -> m.bounds.maxByOrNull { it.height() }?.let { m.textStartIndex to it } }
                }
            }
        })
    }

    override fun close() = renderer.close()
}

@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
private class PreVDocument(private val renderer: PdfRendererPreV) : PdfiumDocument() {
    override val pageCount get() = renderer.pageCount

    override fun <T> withPage(index: Int, block: (OpenPage) -> T): T = opened { renderer.openPage(index) }.use { page ->
        // Not there. PDFium believes the count of the page tree, and opens the pages that it does not have with no
        // size.
        if (page.width <= 0 || page.height <= 0) throw PageNotThereException()
        block(object : OpenPage {
            override val width = page.width
            override val height = page.height
            override fun render(bitmap: Bitmap, transform: Matrix?) =
                page.render(bitmap, null, transform, RenderParams.Builder(RenderParams.RENDER_MODE_FOR_DISPLAY).build())

            override fun text(): List<TextLine> =
                linesOf(page.textContents.joinToString("\n") { it.text }, width, height) { line ->
                    page.searchText(
                        line,
                    ).mapNotNull { m -> m.bounds.maxByOrNull { it.height() }?.let { m.textStartIndex to it } }
                }
        })
    }

    override fun close() = renderer.close()
}
