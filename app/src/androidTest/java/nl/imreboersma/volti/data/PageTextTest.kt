package nl.imreboersma.volti.data

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.ext.SdkExtensions
import androidx.core.graphics.applyCanvas
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import nl.imreboersma.volti.render.openIsolated
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

/** The text of a first page, through the isolated renderer, as Rename reads it. */
@RunWith(AndroidJUnit4::class)
class PageTextTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val tmp = TemporaryFolder()

    /** The files in assets/, made by make_hostile_pdfs.py. */
    private fun fixture(path: String): Uri = Uri.fromFile(
        File(tmp.root, path.substringAfter('/')).also { file ->
            instrumentation.context.assets.open(path).use { input -> file.outputStream().use(input::copyTo) }
        },
    )

    @Test
    fun readsTheCreditsOfAnEngravedPart() {
        assumeTrue(hasText)
        val lines = openIsolated(instrumentation.targetContext, fixture("text/credits.pdf")).use { it.pageText(0) }
        assertEquals(
            Credits(composer = "Georges Bizet", arranger = "J. Smith", title = "Farandole", part = "Horn in F"),
            readCredits(lines),
        )
    }

    /** A scan: the first page is one picture, so the PDF has no text. OCR reads it, on every Android version. */
    @Test
    fun readsTheCreditsOfAScan() {
        val file = File(tmp.root, "scan.pdf").apply { writeBytes(creditsScan()) }
        val credits = openIsolated(instrumentation.targetContext, Uri.fromFile(file)).use { doc ->
            assertEquals("a scan has no text", emptyList<TextLine>(), doc.pageText(0))
            readCredits(doc.readText(0))
        }
        assertEquals(Credits(composer = "Georges Bizet", title = "Farandole", part = "Horn in F"), credits)
    }

    /** #113: the red stamp of the orchestra that bought the part covers the composer. OCR still reads the composer. */
    @Test
    fun aColoredStampOverTheComposerIsLeftOut() {
        val file = File(tmp.root, "stamped.pdf").apply { writeBytes(creditsScan(colorStamp = "ORKEST")) }
        val credits = openIsolated(instrumentation.targetContext, Uri.fromFile(file)).use {
            readCredits(
                it.readText(0),
                scan = true,
            )
        }
        assertEquals("Georges Bizet", credits.composer)
    }

    @Test
    fun aFloodOfTextStaysSmall() {
        val lines = openIsolated(
            instrumentation.targetContext,
            fixture("hostile/text-flood.pdf"),
        ).use { it.pageText(0) }
        assertTrue("at most $MAX_TEXT_LINES lines, but ${lines.size}", lines.size <= MAX_TEXT_LINES)
        assertTrue("the lines that it can read", !hasText || lines.isNotEmpty())
        assertTrue("no line longer than $MAX_LINE_LENGTH", lines.all { it.text.length <= MAX_LINE_LENGTH })
    }
}

/** Android 14 without the update of PdfRendererPreV has no text. OCR (#105) reads those parts. */
val hasText = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM ||
    SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13

// A4 at 72 points an inch, and a scan of it at 150 dpi.
private const val PAGE_WIDTH = 595
private const val PAGE_HEIGHT = 842
private const val SCAN_WIDTH = 1240
private const val SCAN_HEIGHT = 1754

/**
 * A scanned first page of [title], Horn in F, by Georges Bizet: one picture, so the PDF has no text. [stamp]: a large
 * stamp above the title, as a library or an orchestra presses on its copies. [colorStamp]: a red stamp over the
 * composer.
 */
fun creditsScan(title: String = "Farandole", stamp: String? = null, colorStamp: String? = null): ByteArray {
    val picture = Bitmap.createBitmap(SCAN_WIDTH, SCAN_HEIGHT, Bitmap.Config.ARGB_8888).applyCanvas {
        drawColor(Color.WHITE)
        val ink = Paint().apply { isAntiAlias = true }
        val below = if (stamp == null) 0f else 120f
        if (stamp != null) {
            ink.textSize = 90f
            ink.textAlign = Paint.Align.CENTER
            drawText(stamp, SCAN_WIDTH / 2f, 110f, ink)
        }
        ink.textSize = 70f
        ink.textAlign = Paint.Align.CENTER
        drawText(title, SCAN_WIDTH / 2f, 150f + below, ink)
        ink.textSize = 30f
        ink.textAlign = Paint.Align.LEFT
        drawText("Horn in F", 80f, 260f + below, ink)
        ink.textAlign = Paint.Align.RIGHT
        drawText("Georges Bizet", SCAN_WIDTH - 80f, 260f + below, ink)
        if (colorStamp != null) {
            ink.color = Color.rgb(200, 30, 40)
            // Ink on paper: the black under the stamp stays black.
            ink.blendMode = BlendMode.MULTIPLY
            ink.textSize = 60f
            drawText(colorStamp, SCAN_WIDTH - 120f, 275f + below, ink)
        }
    }
    return java.io.ByteArrayOutputStream().also { out ->
        PdfDocument().apply {
            val page = startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
            page.canvas.drawBitmap(picture, null, Rect(0, 0, PAGE_WIDTH, PAGE_HEIGHT), null)
            finishPage(page)
            writeTo(out)
            close()
        }
    }.toByteArray()
}
