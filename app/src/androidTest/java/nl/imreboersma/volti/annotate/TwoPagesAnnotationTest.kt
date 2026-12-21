package nl.imreboersma.volti.annotate

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.data.ReaderSettings
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.ToolbarPlace
import nl.imreboersma.volti.data.ToolbarTool
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

/**
 * The check of #96: with two pages, I annotate on both, also zoomed in as one sheet. The pen events go to the screen
 * itself, so this needs a screen that shows two pages: a tablet on its side. On a smaller screen it does not run.
 */
@RunWith(AndroidJUnit4::class)
class TwoPagesAnnotationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val marks = StandardMarkChoices()

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var nav: NavHostController
    private lateinit var scoreKey: String
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = VoltiDatabase.get(context)
    private val settings = ReaderSettingsStore(context)
    private lateinit var before: ReaderSettings

    @Before
    fun setUp() {
        before = runBlocking { settings.settings.first() }
        runBlocking {
            settings.setTwoPages(true)
            settings.setHalfPageTurns(false)
            settings.setInverted(false) // The marks are checked on screen, on white paper.
            settings.setToolbarPlace(ToolbarPlace.BOTTOM) // The pen writes where a toolbar at a side can be.
            settings.setToolbarTools(ToolbarTool.of(null)) // Every tool, in the standard order.
        }
    }

    /**
     * A score of four pages, opened to annotate. Page 2 has a red block near its left edge, at [RED] (points), and
     * nothing else. With [cropped] margins, each page has only a black frame [FRAME] points in from its edges, so the
     * crop takes that much off each side.
     */
    private fun open(cropped: Boolean = false) {
        runBlocking { settings.setCropMargins(cropped) }
        val file = File(tmp.root, "score.pdf")
        val doc = PdfDocument()
        val frame = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        repeat(4) { i ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            if (cropped) {
                page.canvas.drawRect(FRAME, FRAME, 595 - FRAME, 842 - FRAME, frame)
            } else if (i == 1) {
                page.canvas.drawRect(RED[0], RED[1], RED[2], RED[3], Paint().apply { color = Color.RED })
            }
            doc.finishPage(page)
        }
        file.outputStream().use(doc::writeTo)
        doc.close()
        scoreKey = "local:" + MessageDigest.getInstance("MD5").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        compose.runOnUiThread { nav.navigate(Reader(Uri.fromFile(file).toString())) }
        compose.waitUntil(10_000) { showing("Pages 1 and 2 of 4") || showing("Page 1 of 4") }
        assumeTrue("a screen that shows two pages", showing("Pages 1 and 2 of 4"))
        compose.waitUntil(10_000) { inkReady() }
        while (compose.onAllNodesWithContentDescription("Done").fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithContentDescription("Annotate").performClick()
            compose.waitForIdle()
        }
    }

    @After
    fun clean() = runBlocking {
        db.openHelper.writableDatabase.execSQL("DELETE FROM annotation_stroke WHERE scoreKey = ?", arrayOf(scoreKey))
        db.openHelper.writableDatabase.execSQL("DELETE FROM annotation_symbol WHERE scoreKey = ?", arrayOf(scoreKey))
        settings.setTwoPages(before.twoPages)
        settings.setHalfPageTurns(before.halfPageTurns)
        settings.setCropMargins(before.cropMargins)
        settings.setInverted(before.inverted)
        settings.setToolbarPlace(before.toolbarPlace)
        settings.setToolbarTools(before.toolbarTools)
    }

    private fun showing(description: String) = compose.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, description),
    ).fetchSemanticsNodes().isNotEmpty()

    private fun inkReady() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(InkReady)).fetchSemanticsNodes()
        .isNotEmpty()

    private fun pages(table: String): List<Int> = db.openHelper.readableDatabase.query(
        "SELECT page FROM $table WHERE scoreKey = ? ORDER BY rowid",
        arrayOf(scoreKey),
    ).use { c -> generateSequence { if (c.moveToNext()) c.getInt(0) else null }.toList() }

    private val downTime = SystemClock.uptimeMillis()

    /** One pointer, the pen or a [finger], at [x], [y]. */
    private fun send(action: Int, x: Float, y: Float, id: Int = 0, finger: Boolean = false) =
        send(action, listOf(Triple(id, x, y)), finger)

    private fun send(action: Int, touches: List<Triple<Int, Float, Float>>, fingers: Boolean) {
        val properties = touches.map { (id) ->
            MotionEvent.PointerProperties().apply {
                this.id = id
                toolType = if (fingers) MotionEvent.TOOL_TYPE_FINGER else MotionEvent.TOOL_TYPE_STYLUS
            }
        }.toTypedArray()
        val coords = touches.map { (_, x, y) ->
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                pressure = 1f
            }
        }.toTypedArray()
        val event = MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, touches.size, properties, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN or InputDevice.SOURCE_STYLUS, 0,
        )
        InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, true)
        event.recycle()
    }

    private fun stroke(x: Float, y: Float) {
        send(MotionEvent.ACTION_DOWN, x, y)
        repeat(4) { send(MotionEvent.ACTION_MOVE, x + 20f * (it + 1), y + 10f * (it + 1)) }
        send(MotionEvent.ACTION_UP, x + 80f, y + 40f)
        compose.waitForIdle()
    }

    private val screen get() = compose.activity.window.decorView.let { it.width.toFloat() to it.height.toFloat() }

    /** How many pixels near [x], [y] are not the white of the paper. */
    private fun marked(x: Float, y: Float): Int {
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        var count = 0
        for (px in x.toInt()..(x + 80).toInt()) {
            for (py in y.toInt()..(y + 40).toInt()) {
                val c = image.getPixel(px, py)
                if (Color.red(c) + Color.green(c) + Color.blue(c) < 600) count++
            }
        }
        return count
    }

    /** A tap with a finger on the reader that shows [shown]: on its right half a turn forward, on the left half back. */
    private fun tap(shown: String, forward: Boolean) =
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, shown)).performTouchInput {
            click(Offset(if (forward) width * 0.75f else width * 0.25f, height / 2f))
        }

    /** A stroke on the right page is kept on that page, and shows there after a turn on and back. */
    @Test
    fun aStrokeOnTheRightPageIsKeptThere() {
        open()
        val (width, height) = screen
        val x = width * 0.72f
        val y = height * 0.75f
        val clean = marked(x, y)
        stroke(x, y)
        compose.waitUntil(5_000) { pages("annotation_stroke").isNotEmpty() }
        assertEquals("on page 2", listOf(1), pages("annotation_stroke"))

        compose.onNodeWithContentDescription("Done").performClick()
        tap("Pages 1 and 2 of 4", forward = true)
        compose.waitUntil(10_000) { showing("Pages 3 and 4 of 4") }
        tap("Pages 3 and 4 of 4", forward = false)
        compose.waitUntil(10_000) { showing("Pages 1 and 2 of 4") }
        compose.waitUntil(5_000) { marked(x, y) > clean + 20 }
    }

    /** Zoomed in as one sheet, a symbol that I place on the red block of page 2 lands on it in the page. */
    @Test
    fun zoomedInAMarkLandsWhereIPutIt() {
        open()
        zoomIn()
        assertEquals("nothing drawn by the fingers", listOf<Int>(), pages("annotation_stroke"))

        compose.onNodeWithContentDescription("Symbols").performClick()
        compose.onNodeWithContentDescription("Fermata").performClick()
        val (redX, redY) = redOnScreen()
        send(MotionEvent.ACTION_DOWN, redX, redY)
        send(MotionEvent.ACTION_UP, redX, redY)
        compose.waitUntil(5_000) { pages("annotation_symbol").isNotEmpty() }
        assertEquals("on page 2", listOf(1), pages("annotation_symbol"))
        val (x, y) = db.openHelper.readableDatabase.query(
            "SELECT x, y FROM annotation_symbol WHERE scoreKey = ?",
            arrayOf(scoreKey),
        ).use {
            it.moveToFirst()
            it.getFloat(0) to it.getFloat(1)
        }
        // Page units: the width of the page is 1000.
        val units = PAGE_WIDTH / 595f
        assertTrue("x $x in the block", x in RED[0] * units..RED[2] * units)
        assertTrue("y $y in the block", y in RED[1] * units..RED[3] * units)
    }

    /** Two fingers move apart in the middle, where the pages meet. */
    private fun zoomIn() {
        val (width, height) = screen
        val cx = width / 2
        val cy = height * 0.6f
        send(MotionEvent.ACTION_DOWN, cx - 60f, cy, id = 5, finger = true)
        var spread = 60f
        val two = { listOf(Triple(5, cx - spread, cy), Triple(6, cx + spread, cy)) }
        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), two(), fingers = true)
        repeat(6) {
            spread += 40f
            send(MotionEvent.ACTION_MOVE, two(), fingers = true)
        }
        send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), two(), fingers = true)
        send(MotionEvent.ACTION_UP, cx - spread, cy, id = 5, finger = true)
        compose.waitUntil(5_000) { showing("Zoomed in") }
    }

    /**
     * The check of #100: zoomed in, the music becomes sharp when the fingers rest. Stretched, the edge of the red block
     * is soft: pixels between red and white. Rendered sharp, it is hard.
     */
    @Test
    fun zoomedInThePagesBecomeSharp() {
        open()
        zoomIn()
        compose.waitUntil(5_000) { softEdge() <= 2 }
    }

    /** How many pixels on the row through the red block are neither red nor white: its soft edges. */
    private fun softEdge(): Int {
        val (_, redY) = redOnScreen()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        return (0 until image.width).count { x ->
            val c = image.getPixel(x, redY.toInt())
            val red = Color.red(c) > 240 && Color.green(c) < 15 && Color.blue(c) < 15
            val white = Color.red(c) > 240 && Color.green(c) > 240 && Color.blue(c) > 240
            !red && !white && Color.red(c) > 200 // Between red and white, not a mark or the toolbar.
        }
    }

    /**
     * With the margins cropped, a symbol at the right edge of the left page stays on it. The right page's cropped
     * margin is under it, and does not take it.
     */
    @Test
    fun withCroppedMarginsAMarkByTheMiddleStaysOnItsPage() {
        open(cropped = true)
        val (width, height) = screen
        val y = height / 2
        // The right edge of the left page's frame: the last black pixel left of the middle.
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val edge = (0 until (width / 2).toInt()).last { x ->
            val c = image.getPixel(x, y.toInt())
            Color.red(c) + Color.green(c) + Color.blue(c) < 200
        }
        compose.onNodeWithContentDescription("Symbols").performClick()
        compose.onNodeWithContentDescription("Fermata").performClick()
        send(MotionEvent.ACTION_DOWN, edge - 6f, y)
        send(MotionEvent.ACTION_UP, edge - 6f, y)
        compose.waitUntil(5_000) { pages("annotation_symbol").isNotEmpty() }
        assertEquals("on page 1", listOf(0), pages("annotation_symbol"))
    }

    /** The middle of the red block as it shows now. */
    private fun redOnScreen(): Pair<Float, Float> {
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        var sumX = 0L
        var sumY = 0L
        var count = 0
        for (px in 0 until image.width step 2) {
            for (py in 0 until image.height step 2) {
                val c = image.getPixel(px, py)
                if (Color.red(c) > 200 && Color.green(c) < 60 && Color.blue(c) < 60) {
                    sumX += px
                    sumY += py
                    count++
                }
            }
        }
        assertTrue("the red block shows", count > 100)
        return sumX.toFloat() / count to sumY.toFloat() / count
    }

    private companion object {
        /** Left, top, right and bottom of the red block on page 2, in points, near its left edge. */
        val RED = floatArrayOf(20f, 480f, 120f, 540f)

        /** How far in from the edges of each page its frame is, in points, when the margins are cropped. */
        const val FRAME = 60f
    }
}
