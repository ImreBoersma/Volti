package nl.imreboersma.volti.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.RenderParams
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import androidx.annotation.RequiresExtension
import androidx.core.graphics.createBitmap
import java.io.Closeable
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.roundToInt

data class PixelSize(val width: Int, val height: Int)

/** The largest size with the page's aspect ratio that fits inside [max]. All sizes must be positive. */
internal fun fitInside(pageWidth: Int, pageHeight: Int, max: PixelSize): PixelSize {
    require(pageWidth > 0 && pageHeight > 0) { "Page has no size: $pageWidth x $pageHeight" }
    require(max.width > 0 && max.height > 0) { "No room to render: $max" }
    val scale = minOf(max.width.toFloat() / pageWidth, max.height.toFloat() / pageHeight)
    return PixelSize(
        (pageWidth * scale).roundToInt().coerceIn(1, max.width),
        (pageHeight * scale).roundToInt().coerceIn(1, max.height),
    )
}

/** The PDF needs a password. The renderers throw SecurityException for that, as does a lost folder grant. */
class PasswordProtectedException(cause: Throwable) : IOException("Password-protected PDF", cause)

/** The page is not in the file, but its page tree counts it. The score ends before it. */
class PageNotThereException(cause: Throwable? = null) : IOException("Page not in the file", cause)

/** An open PDF. Not thread-safe, and only one page can be open at a time. Use it from one thread. */
interface ScoreDocument : Closeable {
    val pageCount: Int

    /**
     * Renders [area] of page [index] on white, as large as fits inside [max] with that area's aspect ratio.
     * Draws into [reuse] when it has exactly the right size, and then allocates nothing. A smaller area than the whole
     * page crops the margins, so the music fills more of the view.
     */
    fun renderPage(index: Int, max: PixelSize, reuse: Bitmap? = null, area: PageArea = PageArea.WHOLE): Bitmap

    /** Where the music is on page [index], and the colour of its paper, from one small render of the page. */
    fun scanPage(index: Int): PageScan

    /** The lines of text on page [index], with their places. A scan, or a renderer without text, gives none. */
    fun pageText(index: Int): List<TextLine>

    /** The lines of text at the top of page [index], read from its drawing with OCR. Only the renderer can. */
    fun readText(index: Int): List<TextLine> = emptyList()
}
