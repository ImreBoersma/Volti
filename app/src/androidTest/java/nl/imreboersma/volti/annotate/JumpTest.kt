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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

/** A D.S. set with the pen on page 5, back to the segno on page 2, and how the turns take it. */
@RunWith(AndroidJUnit4::class)
class JumpTest {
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
    private lateinit var score: File

    @Before
    fun makeAScore() {
        before = runBlocking { settings.settings.first() }
        // The taps that turn back are at the left, where a toolbar at a side opens its choices.
        runBlocking {
            settings.setToolbarPlace(ToolbarPlace.BOTTOM)
            settings.setToolbarTools(ToolbarTool.of(null)) // Every tool, in the standard order.
        }
        score = File(tmp.root, "score.pdf")
        val doc = PdfDocument()
        repeat(PAGES) { i ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            page.canvas.drawRect(100f, 100f, 150f + 50f * i, 300f, Paint().apply { color = Color.BLACK })
            doc.finishPage(page)
        }
        score.outputStream().use(doc::writeTo)
        doc.close()
        scoreKey = "local:" + MessageDigest.getInstance("MD5").digest(score.readBytes())
            .joinToString("") { "%02x".format(it) }
    }

    @After
    fun cleanUp() {
        db.openHelper.writableDatabase.execSQL("DELETE FROM annotation_jump WHERE scoreKey = ?", arrayOf(scoreKey))
        runBlocking {
            settings.setHalfPageTurns(before.halfPageTurns)
            settings.setToolbarPlace(before.toolbarPlace)
            settings.setToolbarTools(before.toolbarTools)
        }
    }

    private fun open(halfTurns: Boolean) {
        runBlocking { settings.setHalfPageTurns(halfTurns) }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(Reader(Uri.fromFile(score).toString())) }
        waitFor("Page 1 of $PAGES")
        compose.waitUntil(10_000) {
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(InkReady)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun showing(description: String) = compose.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, description),
    ).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(description: String) = compose.waitUntil(10_000) { showing(description) }

    private fun forward() = compose.onRoot().performTouchInput { click(Offset(width * 0.75f, height * 0.5f)) }
    private fun back() = compose.onRoot().performTouchInput { click(Offset(width * 0.25f, height * 0.5f)) }

    /** Turns on until [description] shows. A page takes two turns when half turns are on. */
    private fun forwardTo(description: String) {
        repeat(2 * PAGES) {
            if (showing(description)) return
            forward()
            compose.waitForIdle()
        }
        waitFor(description)
    }

    /** The pen tapped at [fx], [fy] of the screen. */
    private fun penTap(fx: Float, fy: Float) {
        val view = compose.activity.window.decorView
        val down = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val properties = arrayOf(
                MotionEvent.PointerProperties().apply {
                    id = 0
                    toolType = MotionEvent.TOOL_TYPE_STYLUS
                },
            )
            val coords = arrayOf(
                MotionEvent.PointerCoords().apply {
                    x = view.width * fx
                    y = view.height * fy
                    pressure = 1f
                },
            )
            val event = MotionEvent.obtain(
                down, SystemClock.uptimeMillis(), action, 1, properties, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN or InputDevice.SOURCE_STYLUS, 0,
            )
            InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, true)
            event.recycle()
        }
        compose.waitForIdle()
    }

    private fun jumps(): List<Pair<Int, Int>> = db.openHelper.readableDatabase.query(
        "SELECT fromPage, toPage FROM annotation_jump WHERE scoreKey = ?",
        arrayOf(scoreKey),
    ).use { c -> buildList { while (c.moveToNext()) add(c.getInt(0) to c.getInt(1)) } }

    /** On page 5: the jump placed there, then three pages back, its target on page 2. */
    private fun setADsFromPage5ToPage2() {
        forwardTo("Page 5 of $PAGES")
        while (compose.onAllNodesWithContentDescription("Done").fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithContentDescription("Annotate").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithContentDescription("Symbols").performClick()
        // The last in the row of symbols. On a phone, the test scrolls to it.
        compose.onNodeWithContentDescription("Jump").performScrollTo().performClick()
        penTap(0.6f, 0.45f)
        repeat(3) { compose.onNodeWithText("Previous page").performClick() }
        waitFor("Page 2 of $PAGES")
        penTap(0.4f, 0.35f)
        compose.waitUntil(5_000) { jumps().isNotEmpty() }
        assertEquals("one jump, from page 5 to page 2 (0-based)", listOf(4 to 1), jumps())
        compose.onNodeWithContentDescription("Done").performClick()
        // Back where I set it, to play.
        forwardTo("Page 5 of $PAGES")
    }

    /** The milestone's check: at a D.S. three pages back, one turn to the segno, then on from there. */
    @Test
    fun aDsTakesOneTurnBackToTheSegnoThenPlaysOn() {
        open(halfTurns = false)
        setADsFromPage5ToPage2()
        forward()
        waitFor("Page 2 of $PAGES")
        forwardTo("Page 5 of $PAGES")
        forward()
        waitFor("Page 6 of $PAGES")
    }

    @Test
    fun aBackTurnRightAfterTheJumpIsTheDsPageAgain() {
        open(halfTurns = false)
        setADsFromPage5ToPage2()
        forward()
        waitFor("Page 2 of $PAGES")
        back()
        waitFor("Page 5 of $PAGES")
        forward()
        waitFor("Page 2 of $PAGES")
    }

    @Test
    fun withHalfTurnsTheSegnosTopShowsOverTheEndOfTheDsPage() {
        open(halfTurns = true)
        setADsFromPage5ToPage2()
        forward()
        waitFor("Page 5 and the top of 2 of $PAGES")
        forward()
        waitFor("Page 2 of $PAGES")
    }

    private companion object {
        const val PAGES = 6
    }
}
