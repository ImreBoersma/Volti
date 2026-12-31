package nl.imreboersma.volti.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.annotate.InkReady
import nl.imreboersma.volti.annotate.StandardMarkChoices
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.setLinesView
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs

/** My marks in the system-by-system view (M19): on the same notes as on the whole page, and the other way round. */
@RunWith(AndroidJUnit4::class)
class LinesMarksTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val marks = StandardMarkChoices()

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var nav: NavHostController
    private lateinit var score: Reader
    private lateinit var scoreKey: String
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val settings = ReaderSettingsStore(context)
    private val before = runBlocking { settings.settings.first() }

    /** One page with ten staves. */
    @Before
    fun openAScore() {
        runBlocking {
            settings.setInverted(false)
            settings.setCropMargins(false)
        }
        val file = File(tmp.root, "score.pdf")
        val doc = PdfDocument()
        val ink = Paint().apply { color = Color.BLACK }
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        repeat(10) { staff ->
            repeat(5) { line ->
                val y = 60f + staff * 75f + line * 6f
                page.canvas.drawRect(40f, y, 555f, y + 1f, ink)
            }
        }
        doc.finishPage(page)
        file.outputStream().use(doc::writeTo)
        doc.close()
        val md5 = MessageDigest.getInstance("MD5").digest(file.readBytes())
        scoreKey = "local:" + md5.joinToString("") { "%02x".format(it) }
        score = Reader(Uri.fromFile(file).toString())
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(score) }
        compose.waitUntil(10_000) { compose.onAllNodes(wholePage).fetchSemanticsNodes().isNotEmpty() }
    }

    @After
    fun putBack() {
        runBlocking {
            settings.setLinesView(score.uri, false)
            settings.setInverted(before.inverted)
            settings.setCropMargins(before.cropMargins)
        }
        VoltiDatabase.get(context).openHelper.writableDatabase
            .execSQL("DELETE FROM annotation_stroke WHERE scoreKey = ?", arrayOf(scoreKey))
    }

    private val wholePage = SemanticsMatcher("a whole page") { node ->
        node.config.getOrElse(SemanticsProperties.StateDescription) { "" }.startsWith("Page")
    }
    private val zoomed = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Zoomed in")

    private fun capture(): Bitmap = compose.onRoot().captureToImage().asAndroidBitmap()

    /** The middle of each run of rows with a pixel that is [wanted] between [from] and [to] of the width. */
    private fun Bitmap.rows(from: Float, to: Float, wanted: (Int) -> Boolean): List<Int> {
        val pixels = IntArray((width * (to - from)).toInt().coerceAtLeast(1))
        val found = (0 until height).filter { y ->
            getPixels(pixels, 0, pixels.size, (width * from).toInt(), y, pixels.size, 1)
            pixels.any(wanted)
        }
        val runs = mutableListOf<MutableList<Int>>()
        found.forEach { y -> if (runs.lastOrNull()?.last() == y - 1) runs.last() += y else runs += mutableListOf(y) }
        return runs.map { it[it.size / 2] }
    }

    private fun Bitmap.staffLines() = rows(STAFF_COLUMN, STAFF_COLUMN) { Color.red(it) < 110 && Color.green(it) < 110 }

    private fun Bitmap.redRows(): List<Int> {
        val pixels = IntArray((width * (MARKS_TO - MARKS_FROM)).toInt())
        return (0 until height).filter { y ->
            getPixels(pixels, 0, pixels.size, (width * MARKS_FROM).toInt(), y, pixels.size, 1)
            pixels.any(::isRed)
        }
    }

    private fun isRed(pixel: Int) = Color.red(pixel) > 150 && Color.green(pixel) < 110

    /** Anywhere in the middle: the two views place a page differently across the screen. */
    private fun Bitmap.redMarks() = rows(MARKS_FROM, MARKS_TO, ::isRed)

    /** Waits until [count] marks show, and gives the screen then. */
    private fun screenWithMarks(count: Int): Bitmap {
        var screen = capture()
        compose.waitUntil(10_000) {
            screen = capture()
            screen.redMarks().size == count
        }
        return screen
    }

    private fun annotate() {
        compose.waitUntil(10_000) {
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(InkReady)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Annotate").performClick()
        compose.onNode(hasContentDescription("Pen colour", substring = true)).performClick()
        compose.onNodeWithContentDescription("Red").performClick()
        compose.waitForIdle()
    }

    private fun done() {
        compose.onNodeWithContentDescription("Done").performClick()
        compose.waitForIdle()
    }

    private fun writeAt(y: Int) {
        compose.onRoot().performTouchInput {
            swipe(
                Offset(width * 0.48f, y.toFloat()),
                Offset(width * 0.56f, y.toFloat()),
            )
        }
        compose.waitForIdle()
    }

    private fun assertOn(line: Int, mark: Int, screen: Bitmap) {
        val at = screen.staffLines()[line]
        assertEquals("on staff line $line at $at: ${screen.redMarks()}", true, abs(mark - at) <= NEAR)
    }

    @Test
    fun aMarkStaysOnItsNotesInBothViews() {
        // On the whole page: one mark on the third staff, one in the margin above the music.
        val page = capture()
        val third = page.staffLines()[THIRD_STAFF]
        annotate()
        writeAt(third)
        writeAt(page.staffLines().first() / 2)
        done()
        screenWithMarks(2)

        compose.onNodeWithContentDescription("Show the lines large").performClick()
        val lines = screenWithMarks(2)
        assertEquals("the margin mark, above the music", true, lines.redMarks()[0] < lines.staffLines()[0])
        assertOn(THIRD_STAFF, lines.redMarks()[1], lines)

        // In the view, zoomed in around the second staff: the point under the middle of the fingers stays.
        val second = lines.staffLines()[SECOND_STAFF]
        annotate()
        compose.onRoot().performTouchInput {
            val middle = Offset(width * MARK_COLUMN, second.toFloat())
            val near = Offset(60f, 0f)
            val far = Offset(200f, 0f)
            pinch(middle - near, middle - far, middle + near, middle + far)
        }
        compose.waitUntil(5_000) { compose.onAllNodes(zoomed).fetchSemanticsNodes().isNotEmpty() }
        writeAt(second)
        done()
        val again = screenWithMarks(3)
        assertOn(SECOND_STAFF, again.redMarks()[1], again)

        compose.onNodeWithContentDescription("Show whole pages").performClick()
        val whole = screenWithMarks(3)
        assertOn(SECOND_STAFF, whole.redMarks()[1], whole)
        assertOn(THIRD_STAFF, whole.redMarks()[2], whole)

        // Where I correct the lines, the page shows smaller, with the marks at the same places on it.
        compose.onNodeWithContentDescription("Show the lines large").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(line(1)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Correct the lines").performClick()
        val border = hasContentDescription("Border 1")
        compose.waitUntil(10_000) { compose.onAllNodes(border).fetchSemanticsNodes().isNotEmpty() }
        val (top, middle, bottom) = screenWithMarks(3).redMarks()
        val (a, b, c) = whole.redMarks()
        assertEquals((b - a).toFloat() / (c - a), (middle - top).toFloat() / (bottom - top), 0.02f)
    }

    @Test
    fun aStrokeStaysOnTheMusicAlsoOffTheLinesAndThroughATurn() {
        val third = capture().staffLines()[THIRD_STAFF]
        compose.onNodeWithContentDescription("Show the lines large").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(line(1)).fetchSemanticsNodes().isNotEmpty() }
        val first = capture().staffLines().first()
        // Up, off the top of the first line.
        annotate()
        compose.onRoot().performTouchInput {
            swipe(Offset(width * MARK_COLUMN, third.toFloat()), Offset(width * MARK_COLUMN, 1f))
        }
        // Above the toolbar: its colour button is red too.
        fun Bitmap.written() = redRows().filter { it < height * 0.8f }
        var up = capture()
        compose.waitUntil(10_000) {
            up = capture()
            up.written().isNotEmpty()
        }
        assertEquals("ends on the first line: ${up.written().first()}", true, up.written().first() >= first - NEAR)

        // The pedal turns while the pen is on the third staff. The stroke stays there.
        compose.onRoot().performTouchInput {
            down(Offset(width * 0.6f, third.toFloat()))
            moveBy(Offset(40f, 0f))
        }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_PAGE_DOWN)
        compose.waitUntil(10_000) { compose.onAllNodes(line(1)).fetchSemanticsNodes().isEmpty() }
        compose.onRoot().performTouchInput {
            moveBy(Offset(40f, 0f))
            up()
        }
        done()
        compose.onNodeWithContentDescription("Show whole pages").performClick()
        val whole = screenWithMarks(1) // Both strokes meet in the rows of the third staff.
        val lines = whole.staffLines()
        assertEquals("nothing above the music", true, whole.redRows().first() >= lines.first() - NEAR)
        assertEquals("nothing below the third staff", true, whole.redRows().last() <= lines[THIRD_STAFF] + NEAR)
    }

    private fun line(number: Int) = hasContentDescription("Line $number of page 1")

    private companion object {
        /** Away from the marks, and on the page also when it shows whole in landscape. */
        const val STAFF_COLUMN = 0.4f
        const val MARK_COLUMN = 0.52f
        const val MARKS_FROM = 0.3f
        const val MARKS_TO = 0.7f

        /** The third line (of five) of the second and of the third staff. */
        const val SECOND_STAFF = 7
        const val THIRD_STAFF = 12

        /** Pixels: the width of the pen and a line. */
        const val NEAR = 6
    }
}
