package nl.imreboersma.volti.data

import android.net.Uri
import android.os.Build
import android.os.ext.SdkExtensions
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

    /** Android 14 without the update of PdfRendererPreV has no text. OCR (#105) reads those parts. */
    private val hasText = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM ||
        SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13

    @Test
    fun readsTheCreditsOfAnEngravedPart() {
        assumeTrue(hasText)
        val lines = openIsolated(instrumentation.targetContext, fixture("text/credits.pdf")).use { it.pageText(0) }
        assertEquals(
            Credits(composer = "Georges Bizet", arranger = "J. Smith", title = "Farandole", part = "Horn in F"),
            readCredits(lines),
        )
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
