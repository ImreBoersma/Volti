package nl.imreboersma.volti.annotate

import android.database.sqlite.SQLiteFullException
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.ToolbarPlace
import nl.imreboersma.volti.data.ToolbarTool
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import kotlin.math.hypot

/** A pen writes while a hand rests on the glass, as on a stand. The pen draws, and the hand turns nothing. */
@RunWith(AndroidJUnit4::class)
class AnnotationInputTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val marks = StandardMarkChoices()

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var nav: NavHostController
    private lateinit var scoreKey: String
    private lateinit var score: Reader
    private val db = VoltiDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)

    // The colours on screen are checked as they are on paper, also when this device shows white on black.
    private val readerSettings = ReaderSettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
    private val wasInverted = runBlocking { readerSettings.settings.first().inverted }

    // The taps between buttons are measured on the toolbar at the bottom.
    private val wasPlace = runBlocking { readerSettings.settings.first().toolbarPlace }
    private val wasTools = runBlocking { readerSettings.settings.first().toolbarTools }
    private val wasCropped = runBlocking { readerSettings.settings.first().cropMargins }
    private val wasHalf = runBlocking { readerSettings.settings.first().halfPageTurns }

    @Before
    fun openAScore() {
        runBlocking {
            readerSettings.setInverted(false)
            readerSettings.setToolbarPlace(ToolbarPlace.BOTTOM)
            readerSettings.setToolbarTools(ToolbarTool.of(null)) // Every tool, in the standard order.
            // The whole page, with its paper around the block, also where the page fills the width of a portrait
            // window. A crop leaves only about 3% of the width as paper left of the block (#124).
            readerSettings.setCropMargins(false)
            readerSettings.setHalfPageTurns(false) // One turn is one page (#123).
        }
        val file = File(tmp.root, "score.pdf")
        val doc = PdfDocument()
        repeat(2) { i ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            page.canvas.drawRect(100f, 100f, 200f + 100f * i, 300f, Paint().apply { color = Color.BLACK })
            doc.finishPage(page)
        }
        file.outputStream().use(doc::writeTo)
        doc.close()
        scoreKey = "local:" + MessageDigest.getInstance(
            "MD5",
        ).digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        score = Reader(Uri.fromFile(file).toString())
        compose.runOnUiThread { nav.navigate(score) }
        compose.waitUntil(10_000) { showing("Page 1 of 2") }
        // The score's key and stored strokes load before the pen can write.
        compose.waitUntil(
            10_000,
        ) { compose.onAllNodes(SemanticsMatcher.keyIsDefined(InkReady)).fetchSemanticsNodes().isNotEmpty() }
    }

    @After
    fun removeTheMarks() {
        runBlocking {
            readerSettings.setInverted(wasInverted)
            readerSettings.setToolbarPlace(wasPlace)
            readerSettings.setToolbarTools(wasTools)
            readerSettings.setCropMargins(wasCropped)
            readerSettings.setHalfPageTurns(wasHalf)
        }
        db.openHelper.writableDatabase.execSQL("DELETE FROM annotation_stroke WHERE scoreKey = ?", arrayOf(scoreKey))
        db.openHelper.writableDatabase.execSQL("DELETE FROM annotation_symbol WHERE scoreKey = ?", arrayOf(scoreKey))
    }

    private fun showing(description: String) = compose.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, description),
    ).fetchSemanticsNodes().isNotEmpty()

    private fun strokes(): Int = db.openHelper.readableDatabase.query(
        "SELECT COUNT(*) FROM annotation_stroke WHERE scoreKey = ?",
        arrayOf(scoreKey),
    )
        .use {
            it.moveToFirst()
            it.getInt(0)
        }

    /** A touch on screen: pointer [id] with [tool] at [x], [y]. */
    private class Touch(val id: Int, val tool: Int, var x: Float, var y: Float)

    private val downTime = SystemClock.uptimeMillis()

    private fun send(action: Int, vararg touches: Touch) {
        val event = motion(action, *touches)
        InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, true)
        event.recycle()
    }

    private fun motion(action: Int, vararg touches: Touch): MotionEvent {
        val properties = touches.map {
            MotionEvent.PointerProperties().apply {
                id = it.id
                toolType = it.tool
            }
        }.toTypedArray()
        val coords = touches.map {
            MotionEvent.PointerCoords().apply {
                x = it.x
                y = it.y
                pressure = 1f
            }
        }.toTypedArray()
        return MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, touches.size, properties, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN or InputDevice.SOURCE_STYLUS, 0,
        )
    }

    private fun pointer(action: Int, index: Int) = action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    /** Somewhere in the middle of the screen, away from the corner buttons. */
    private fun spot(fx: Float, fy: Float): Pair<Float, Float> {
        val view = compose.activity.window.decorView
        return view.width * fx to view.height * fy
    }

    private fun pen(): Touch = spot(0.3f, 0.4f).let { (x, y) -> Touch(0, MotionEvent.TOOL_TYPE_STYLUS, x, y) }
    private fun palm(id: Int): Touch = spot(0.75f, 0.7f).let { (x, y) -> Touch(id, MotionEvent.TOOL_TYPE_FINGER, x, y) }

    private fun finished() {
        compose.waitForIdle()
        compose.waitUntil(5_000) { strokes() > 0 }
    }

    @Test
    fun aHandThatLandsAfterThePenAndLiftsLast() {
        val pen = pen()
        send(MotionEvent.ACTION_DOWN, pen)
        pen.x += 40f
        send(MotionEvent.ACTION_MOVE, pen)
        val palm = palm(1)
        send(pointer(MotionEvent.ACTION_POINTER_DOWN, 1), pen, palm)
        pen.x += 40f
        send(MotionEvent.ACTION_MOVE, pen, palm)
        send(pointer(MotionEvent.ACTION_POINTER_UP, 0), pen, palm) // The pen lifts first,
        palm.y += 5f
        send(MotionEvent.ACTION_MOVE, palm) // the hand moves on its own (this crashed before),
        send(MotionEvent.ACTION_UP, palm) // and lifts.
        finished()
        assertEquals("one stroke, the pen's", 1, strokes())
        assertEquals("the hand didn't turn the page", "Page 1 of 2", shown())
    }

    /** Which page shows. This is the state of the page itself, not of the toolbar ("Colours hidden"). */
    private fun shown() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
        .fetchSemanticsNodes().map { it.config[SemanticsProperties.StateDescription] }.filter {
            it.startsWith(
                "Page ",
            )
        }.joinToString()

    private fun symbols(): Int = db.openHelper.readableDatabase.query(
        "SELECT COUNT(*) FROM annotation_symbol WHERE scoreKey = ?",
        arrayOf(scoreKey),
    )
        .use {
            it.moveToFirst()
            it.getInt(0)
        }

    /** Where the stored symbols are, in page units, in the order that I placed them. */
    private fun symbolPlaces(): List<Pair<Float, Float>> = db.openHelper.readableDatabase.query(
        "SELECT x, y FROM annotation_symbol WHERE scoreKey = ? ORDER BY rowid",
        arrayOf(scoreKey),
    )
        .use { c -> generateSequence { if (c.moveToNext()) c.getFloat(0) to c.getFloat(1) else null }.toList() }

    /**
     * [touch] lands at a different point, moves to [x], [y] as a hand that aims, and lifts there: fast most of the way,
     * then slower and slower until it rests. Android 17 resamples a touch half a step ahead, and keeps that point while
     * the touch rests and as it lifts. After a fast last step the symbol would land beside the lift point (#6). A hand
     * that places a symbol does not lift at full speed.
     */
    private fun dragTo(touch: Touch, x: Float, y: Float) {
        send(MotionEvent.ACTION_DOWN, touch)
        val length = hypot(x - touch.x, y - touch.y)
        require(length > SLOW_DOWN) { "a drag of $length px is too short to slow down" }
        val (ux, uy) = (x - touch.x) / length to (y - touch.y) / length
        repeat(4) { i ->
            touch.x += (x - ux * SLOW_DOWN - touch.x) / (4 - i)
            touch.y += (y - uy * SLOW_DOWN - touch.y) / (4 - i)
            send(MotionEvent.ACTION_MOVE, touch)
        }
        var left = SLOW_DOWN
        while (left > LAST_STEP) {
            left /= 2
            touch.x = x - ux * left
            touch.y = y - uy * left
            send(MotionEvent.ACTION_MOVE, touch)
        }
        touch.x = x
        touch.y = y
        send(MotionEvent.ACTION_MOVE, touch)
        send(MotionEvent.ACTION_UP, touch)
        compose.waitForIdle()
    }

    @Test
    fun aSymbolFollowsTheTouchAndLandsAboveAFinger() {
        while (compose.onAllNodesWithContentDescription("Done").fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithContentDescription("Annotate").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithContentDescription("Symbols").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Fermata").performClick()
        compose.waitForIdle()
        val (x, y) = spot(0.5f, 0.5f)
        dragTo(spot(0.3f, 0.4f).let { (sx, sy) -> Touch(0, MotionEvent.TOOL_TYPE_STYLUS, sx, sy) }, x, y)
        dragTo(spot(0.6f, 0.3f).let { (sx, sy) -> Touch(0, MotionEvent.TOOL_TYPE_FINGER, sx, sy) }, x, y)
        compose.waitUntil(5_000) { symbolPlaces().size == 2 }
        val (pen, finger) = symbolPlaces()
        assertEquals("both where they lifted, not where they landed", pen.first, finger.first, 0.5f)
        assertTrue("the finger's above its tip: $finger, the pen's at it: $pen", finger.second < pen.second - 10f)
    }

    @Test
    fun aTapBetweenToolbarButtonsPlacesNothing() {
        // The toolbar is open and a symbol is selected. Then a tap just misses a button.
        while (compose.onAllNodesWithContentDescription("Done").fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithContentDescription("Annotate").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithContentDescription("Symbols").performClick()
        compose.waitForIdle()
        if (compose.onAllNodesWithContentDescription("Fermata").fetchSemanticsNodes().isEmpty()) {
            throw AssertionError(compose.onRoot().printToString())
        }
        compose.onNodeWithContentDescription("Fermata").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Eraser").performTouchInput {
            click(Offset(-4.dp.toPx(), centerY))
        } // In the gap before it.
        compose.waitForIdle()
        Thread.sleep(300) // Time for the tap to store a symbol or turn a page, if it does either.
        assertEquals("the tap in the gap stamped nothing", 0, symbols())
        assertEquals("the tap in the gap turned no page", "Page 1 of 2", shown())
    }

    @Test
    fun thePenAlone() {
        val pen = pen()
        send(MotionEvent.ACTION_DOWN, pen)
        pen.x += 40f
        send(MotionEvent.ACTION_MOVE, pen)
        pen.x += 40f
        send(MotionEvent.ACTION_MOVE, pen)
        send(MotionEvent.ACTION_UP, pen)
        finished()
        assertEquals("one stroke, the pen's", 1, strokes())
        assertEquals("the pen didn't turn the page", "Page 1 of 2", shown())
    }

    @Test
    fun twoStrokesWhileTheHandStaysDown() {
        val palm = palm(0)
        send(MotionEvent.ACTION_DOWN, palm) // The hand rests,
        repeat(2) { stroke ->
            val pen = pen().let { Touch(1 + stroke, it.tool, it.x, it.y + 80f * stroke) } // and the pen writes twice.
            send(pointer(MotionEvent.ACTION_POINTER_DOWN, 1), palm, pen)
            pen.x += 40f
            send(MotionEvent.ACTION_MOVE, palm, pen)
            pen.x += 40f
            send(MotionEvent.ACTION_MOVE, palm, pen)
            send(pointer(MotionEvent.ACTION_POINTER_UP, 1), palm, pen)
        }
        compose.waitForIdle()
        compose.waitUntil(5_000) { strokes() >= 2 }
        send(MotionEvent.ACTION_UP, palm)
        assertEquals("both strokes, before the hand lifts", 2, strokes())
    }

    @Test
    fun aStrokeJustLiftedAsIGoIsKept() {
        val pen = pen()
        // The pen draws and lifts, and at the same time the reader goes. This is before ink sends the stroke, a frame
        // later. All of it is one block on the main thread, so nothing else comes between.
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP).forEach { action ->
                if (action == MotionEvent.ACTION_MOVE) pen.x += 40f
                motion(action, pen).also(view::dispatchTouchEvent).recycle()
            }
            nav.popBackStack()
        }
        finished()
        val more = runCatching { compose.waitUntil(2_000) { strokes() > 1 } }.isSuccess
        assertFalse("kept once", more)
    }

    /** In Annotate, a finger draws. A hand that rested while the pen wrote, and stays as the pen lifts, does not. */
    @Test
    fun aHandLeftOnTheGlassAfterThePenDrawsNothing() {
        startAnnotating()
        val pen = pen()
        send(MotionEvent.ACTION_DOWN, pen)
        val palm = palm(1)
        send(pointer(MotionEvent.ACTION_POINTER_DOWN, 1), pen, palm)
        pen.x += 40f
        send(MotionEvent.ACTION_MOVE, pen, palm)
        send(pointer(MotionEvent.ACTION_POINTER_UP, 0), pen, palm) // The pen lifts,
        repeat(3) {
            palm.y += 30f
            send(MotionEvent.ACTION_MOVE, palm) // the hand moves on the glass,
        }
        send(MotionEvent.ACTION_UP, palm) // and lifts.
        finished()
        val more = runCatching { compose.waitUntil(2_000) { strokes() > 1 } }.isSuccess
        assertFalse("the pen's stroke only", more)
    }

    @Test
    fun aHandThatIsAlreadyDownWhenThePenStarts() {
        val palm = palm(0)
        send(MotionEvent.ACTION_DOWN, palm) // The hand rests first,
        val pen = pen().let { Touch(1, it.tool, it.x, it.y) }
        send(pointer(MotionEvent.ACTION_POINTER_DOWN, 1), palm, pen) // then the pen writes.
        pen.x += 40f
        send(MotionEvent.ACTION_MOVE, palm, pen)
        pen.x += 40f
        send(MotionEvent.ACTION_MOVE, palm, pen)
        send(pointer(MotionEvent.ACTION_POINTER_UP, 1), palm, pen)
        send(MotionEvent.ACTION_UP, palm)
        finished()
        assertEquals("one stroke, the pen's", 1, strokes())
        assertEquals("the hand didn't turn the page", true, showing("Page 1 of 2"))
    }

    private fun zoomedIn() = compose.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Zoomed in"),
    )
        .fetchSemanticsNodes().isNotEmpty()

    private fun startAnnotating() {
        while (compose.onAllNodesWithContentDescription("Done").fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithContentDescription("Annotate").performClick()
            compose.waitForIdle()
        }
    }

    /** Two fingers move apart from the middle of the screen. */
    private fun pinch(vararg others: Touch) {
        val (x, y) = spot(0.5f, 0.6f)
        val left = Touch(5, MotionEvent.TOOL_TYPE_FINGER, x - 60f, y)
        val right = Touch(6, MotionEvent.TOOL_TYPE_FINGER, x + 60f, y)
        val all = { arrayOf(*others, left, right) }
        if (others.isEmpty()) {
            send(
                MotionEvent.ACTION_DOWN,
                left,
            )
        } else {
            send(pointer(MotionEvent.ACTION_POINTER_DOWN, others.size), *others, left)
        }
        send(pointer(MotionEvent.ACTION_POINTER_DOWN, others.size + 1), *all())
        repeat(6) {
            left.x -= 40f
            right.x += 40f
            others.forEach { it.y += 4f } // A pen on the glass keeps writing.
            send(MotionEvent.ACTION_MOVE, *all())
        }
        send(pointer(MotionEvent.ACTION_POINTER_UP, others.size + 1), *all())
        if (others.isEmpty()) {
            send(
                MotionEvent.ACTION_UP,
                left,
            )
        } else {
            send(pointer(MotionEvent.ACTION_POINTER_UP, others.size), *others, left)
        }
    }

    @Test
    fun twoFingersZoomInWhileAnnotatingAndNeitherDrawNorTurn() {
        startAnnotating()
        pinch() // In Annotate, one finger draws. The first finger starts a stroke, and the second makes it a zoom.
        compose.waitForIdle()
        assertTrue("zoomed in", zoomedIn())
        assertEquals("the fingers drew nothing", 0, strokes())
        assertEquals("the fingers turned nothing", true, showing("Page 1 of 2"))

        val pen = pen() // The pen still writes, on the enlarged page.
        send(MotionEvent.ACTION_DOWN, pen)
        pen.x += 40f
        send(MotionEvent.ACTION_MOVE, pen)
        send(MotionEvent.ACTION_UP, pen)
        finished()
        assertEquals("one stroke, on the enlarged page", 1, strokes())

        compose.onNodeWithContentDescription("Done").performClick() // Done shows the whole page again.
        compose.waitUntil(5_000) { !zoomedIn() }
    }

    @Test
    fun aHandRestingWhileThePenWritesMovesNothing() {
        startAnnotating()
        val pen = pen()
        send(MotionEvent.ACTION_DOWN, pen)
        pinch(pen) // Two touches of the hand while the pen is down. No zoom, and the page stays under the pen.
        send(MotionEvent.ACTION_UP, pen)
        finished()
        assertTrue("not zoomed", !zoomedIn())
        assertEquals("one stroke, the pen's", 1, strokes())
    }

    /** From a symbol, the pen colour returns me to the pen. It opens the colours, and a second tap closes them. */
    @Test
    fun theColorAfterASymbolIsThePen() {
        pickFermata()
        compose.onNodeWithContentDescription("Pen colour", substring = true).performClick()
        compose.onNodeWithContentDescription("Pen colour", substring = true).performClick()
        assertThePenDraws()
    }

    /** The symbols button toggles, as the rubber does. A second tap selects the pen again. */
    @Test
    fun theSymbolsTappedAgainIsThePen() {
        pickFermata()
        compose.onNodeWithContentDescription("Symbols").performClick()
        assertThePenDraws()
        compose.onNodeWithContentDescription("Symbols").performClick() // Symbols again. The last symbol, not the first.
        compose.onNode(hasContentDescription("Symbols") and hasStateDescription("Fermata")).assertIsSelected()
    }

    private fun pickFermata() {
        startAnnotating()
        compose.onNodeWithContentDescription("Symbols").performClick()
        compose.onNodeWithContentDescription("Fermata").performClick()
        compose.onNodeWithContentDescription("Symbols").assertIsSelected()
    }

    private fun assertThePenDraws() {
        compose.onNodeWithContentDescription("Symbols").assertIsNotSelected()
        val pen = pen()
        send(MotionEvent.ACTION_DOWN, pen)
        pen.x += 40f
        send(MotionEvent.ACTION_MOVE, pen)
        send(MotionEvent.ACTION_UP, pen)
        finished()
        assertEquals("the pen drew", 1, strokes())
        assertEquals("no symbol", 0, symbols())
    }

    /** The eraser chip toggles. A second tap selects the pen again, and the pen draws. */
    @Test
    fun theEraserTappedAgainIsThePen() {
        startAnnotating()
        compose.onNodeWithContentDescription("Eraser").performClick()
        compose.onNodeWithContentDescription("Eraser").assertIsSelected()
        compose.onNodeWithContentDescription("Eraser").performClick()
        compose.onNodeWithContentDescription("Eraser").assertIsNotSelected()
        val pen = pen()
        send(MotionEvent.ACTION_DOWN, pen)
        pen.x += 40f
        send(MotionEvent.ACTION_MOVE, pen)
        send(MotionEvent.ACTION_UP, pen)
        finished()
        assertEquals("the pen drew", 1, strokes())
    }

    /** The highlighter draws a yellow highlight, and a second tap on it selects the pen again. */
    @Test
    fun theHighlighterDrawsYellowAndTappedAgainIsThePen() {
        startAnnotating()
        compose.onNodeWithContentDescription("Highlighter").performClick()
        compose.onNodeWithContentDescription("Highlighter").assertIsSelected()
        val before = screen()
        // Across the left edge of the black block on the page, as across a note: from paper into black.
        val rows = (before.height / 10 until before.height * 3 / 4).filter { row ->
            (0 until before.width step 4).any { dark(before.getPixel(it, row)) }
        }
        val y = rows[rows.size / 2]
        val edge = (0 until before.width).first { dark(before.getPixel(it, y)) }
        assertTrue("paper left of the block", edge >= 60)
        val pen = pen().apply {
            x = edge - 60f
            this.y = y.toFloat()
        }
        val paper = (edge - 40 until edge)
        val xs = (edge - 40 until edge + 140)
        send(MotionEvent.ACTION_DOWN, pen)
        repeat(8) {
            pen.x += 30f
            send(MotionEvent.ACTION_MOVE, pen)
        }
        send(MotionEvent.ACTION_UP, pen)
        finished()
        // Until ink's live layer goes and the page draws the highlight: the black under it is black again, and the
        // paper is yellow (less blue). Between the two, for a frame, neither shows.
        lateinit var after: android.graphics.Bitmap
        compose.waitUntil(5_000) {
            after = screen()
            (edge until edge + 140).all { dark(after.getPixel(it, y)) } &&
                paper.all { x -> (after.getPixel(x, y) and 0xFF) < 200 }
        }
        // Under the music: multiplied with the page, so no pixel is lighter (a black note stays black), and the paper
        // turns yellow (less blue).
        xs.forEach { x ->
            val (was, now) = before.getPixel(x, y) to after.getPixel(x, y)
            listOf(16, 8, 0).forEach { shift ->
                val lighter = (now shr shift and 0xFF) - (was shr shift and 0xFF)
                assertTrue("at $x, ${Integer.toHexString(was)} became ${Integer.toHexString(now)}", lighter <= 2)
            }
        }
        val color = db.openHelper.readableDatabase.query(
            "SELECT color FROM annotation_stroke WHERE scoreKey = ?",
            arrayOf(scoreKey),
        ).use {
            it.moveToFirst()
            it.getInt(0)
        }
        assertEquals("a yellow highlight", HIGHLIGHT, color)
        compose.onNodeWithContentDescription("Highlighter").performClick()
        compose.onNodeWithContentDescription("Highlighter").assertIsNotSelected()
    }

    /** A tap with the Text tool types there. A long press on the text and a drag moves it. */
    @Test
    fun aTextIsTypedWhereITapAndALongPressDragsIt() {
        startAnnotating()
        compose.onNodeWithContentDescription("Text").performClick()
        compose.onNodeWithContentDescription("Text").assertIsSelected()
        val pen = pen()
        send(MotionEvent.ACTION_DOWN, pen)
        send(MotionEvent.ACTION_UP, pen)
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextInput("2x")
        // While I type, the keys are the text's: a space does not turn the page.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_SPACE)
        compose.waitForIdle()
        assertEquals("a space turned no page", "Page 1 of 2", shown())
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitUntil(5_000) { symbols() == 1 }
        assertEquals("the field goes", 0, compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
        val (x, y) = symbolPlaces().single()
        // On its letters, held, then dragged to the right.
        pen.x += 10f
        send(MotionEvent.ACTION_DOWN, pen)
        Thread.sleep(ViewConfiguration.getLongPressTimeout() + 200L)
        repeat(20) {
            pen.x += 10f
            send(MotionEvent.ACTION_MOVE, pen)
        }
        send(MotionEvent.ACTION_MOVE, pen) // At rest before it lifts.
        send(MotionEvent.ACTION_UP, pen)
        compose.waitUntil(5_000) { symbolPlaces().single().first != x }
        val (movedX, movedY) = symbolPlaces().single()
        assertTrue("moved to the right, from $x to $movedX", movedX > x + 10f)
        assertEquals("on the same line", y, movedY, 5f)
        assertEquals("still one text", 1, symbols())
        // The reader has the focus again: the pedal turns.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_PAGE_DOWN)
        compose.waitUntil(5_000) { shown() == "Page 2 of 2" }
    }

    private fun screen() = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()

    private fun dark(pixel: Int) = (pixel shr 16 and 0xFF) + (pixel shr 8 and 0xFF) + (pixel and 0xFF) < 150

    /** The pen writes without Annotate too. Then the message that marks cannot be saved also shows. */
    @Test
    fun marksThatCantBeSavedAreSaidAlsoWithoutAnnotate() = runBlocking {
        MarkWrites.write { throw SQLiteFullException("full") }
        MarkWrites.flush()
        try {
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Can't save your marks", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            MarkWrites.forgetProblem()
        }
    }

    /** In a half view, nothing takes the ink of the pen. But the pen writes, and a finger turns. */
    @Test
    fun thePenNeverTurnsThePageInAHalfView() {
        val settings = ReaderSettingsStore(compose.activity)
        val before = runBlocking { settings.settings.first() }
        runBlocking { settings.setHalfPageTurns(true) }
        try {
            compose.runOnUiThread { nav.navigate(score) } // Read as the score opens.
            compose.waitUntil(
                10_000,
            ) { nav.currentBackStack.value.count { it.destination.hasRoute(Reader::class) } == 2 }
            compose.waitUntil(10_000) { showing("Page 1 of 2") }
            val (x, y) = spot(0.75f, 0.5f)
            val finger = Touch(0, MotionEvent.TOOL_TYPE_FINGER, x, y)
            send(MotionEvent.ACTION_DOWN, finger)
            send(MotionEvent.ACTION_UP, finger)
            compose.waitUntil(10_000) { showing("Page 1 and the top of 2 of 2") }
            val pen = Touch(0, MotionEvent.TOOL_TYPE_STYLUS, x, y)
            send(MotionEvent.ACTION_DOWN, pen)
            pen.y += 40f
            send(MotionEvent.ACTION_MOVE, pen)
            send(MotionEvent.ACTION_UP, pen)
            // A turn goes through the render thread. A turn would show in this time.
            val turned = runCatching { compose.waitUntil(2_000) { showing("Page 2 of 2") } }.isSuccess
            assertFalse("still the half view", turned)
        } finally {
            runBlocking { settings.setHalfPageTurns(before.halfPageTurns) }
        }
    }

    /** A stroke that the system cancels (palm rejection) is not a mark. Volti keeps only the next stroke. */
    @Test
    fun aCancelledStrokeIsNoMark() {
        val pen = pen()
        send(MotionEvent.ACTION_DOWN, pen)
        pen.y += 60f
        send(MotionEvent.ACTION_MOVE, pen)
        send(MotionEvent.ACTION_CANCEL, pen)
        val next = Touch(0, MotionEvent.TOOL_TYPE_STYLUS, pen.x + 120f, pen.y)
        send(MotionEvent.ACTION_DOWN, next)
        next.y += 60f
        send(MotionEvent.ACTION_MOVE, next)
        send(MotionEvent.ACTION_UP, next)
        finished()
        // Ink sends strokes a moment after they end. One more stroke would come in this time.
        val more = runCatching { compose.waitUntil(2_000) { strokes() > 1 } }.isSuccess
        assertFalse("the next stroke only", more)
    }

    private companion object {
        /** In pixels: where a hand that aims slows down, and its last step before it rests. */
        const val SLOW_DOWN = 16f
        const val LAST_STEP = 0.5f
    }
}
