package nl.imreboersma.volti

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.annotate.InkReady
import nl.imreboersma.volti.annotate.StandardMarkChoices
import nl.imreboersma.volti.data.ReaderSettings
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.TapTurns
import nl.imreboersma.volti.data.ToolbarTool
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

/** Page turns by a pedal (a keyboard), TalkBack and swipes, and swipes that must not turn. And Back while I annotate. */
@RunWith(AndroidJUnit4::class)
class ReaderInputTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val marks = StandardMarkChoices()

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var nav: NavHostController
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val settings = ReaderSettingsStore(instrumentation.targetContext)
    private lateinit var before: ReaderSettings
    private lateinit var score: String

    @Before
    fun openAScore() {
        before = runBlocking { settings.settings.first() }
        runBlocking {
            settings.setHalfPageTurns(false)
            settings.setToolbarTools(ToolbarTool.of(null)) // Every tool, in the standard order.
            settings.setTapTurns(TapTurns.HALVES)
        }
        val file = File(tmp.root, "score.pdf")
        val doc = PdfDocument()
        repeat(3) { i ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            page.canvas.drawRect(100f, 100f, 200f + 100f * i, 300f, Paint().apply { color = Color.BLACK })
            doc.finishPage(page)
        }
        file.outputStream().use(doc::writeTo)
        doc.close()
        // Edge to edge, as MainActivity: else Android 14 gives the app no system gesture insets.
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        score = Uri.fromFile(file).toString()
        compose.runOnUiThread { nav.navigate(Reader(score)) }
        waitForPage("Page 1 of 3")
        // Keys go to the window with the focus. On a slow emulator, the page shows before the window has the focus.
        compose.waitUntil(10_000) { compose.activity.hasWindowFocus() }
    }

    @After
    fun restoreSettings() = runBlocking {
        settings.setHalfPageTurns(before.halfPageTurns)
        settings.setToolbarTools(before.toolbarTools)
        settings.setTapTurns(before.tapTurns)
    }

    private fun showing(description: String) = compose.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, description),
    ).fetchSemanticsNodes().isNotEmpty()

    private fun waitForPage(description: String) = compose.waitUntil(10_000) { showing(description) }

    private fun press(code: Int) {
        instrumentation.sendKeyDownUpSync(code)
        compose.waitForIdle()
    }

    private fun inReader() = nav.currentDestination?.hasRoute<Reader>() == true

    @Test
    fun pedalKeysTurnForwardAndBack() {
        press(KeyEvent.KEYCODE_PAGE_DOWN)
        waitForPage("Page 2 of 3")
        press(KeyEvent.KEYCODE_PAGE_UP)
        waitForPage("Page 1 of 3")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitForPage("Page 2 of 3")
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForPage("Page 1 of 3")
        press(KeyEvent.KEYCODE_SPACE)
        waitForPage("Page 2 of 3")
    }

    @Test
    fun aPedalHeldDownTurnsOnce() {
        val now = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PAGE_DOWN, 0))
        repeat(
            3,
        ) {
            instrumentation.sendKeySync(
                KeyEvent(now, now + 500L * (it + 1), KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PAGE_DOWN, it + 1),
            )
        }
        instrumentation.sendKeySync(KeyEvent(now, now + 2000, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_PAGE_DOWN, 0))
        waitForPage("Page 2 of 3")
        Thread.sleep(500) // Time for the repeats of the held key to turn further, if they do.
        compose.waitForIdle()
        assertTrue("one turn, not four", showing("Page 2 of 3"))
    }

    /** The page actions, on the node that TalkBack focuses: the focusable root of the reader. */
    private fun pageAction(label: String) {
        val node = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNode()
        assertTrue("on the focusable node", SemanticsProperties.Focused in node.config)
        compose.runOnUiThread { node.config[SemanticsActions.CustomActions].first { it.label == label }.action() }
    }

    @Test
    fun talkBackTurnsPagesWithActions() {
        pageAction("Next page")
        waitForPage("Page 2 of 3")
        pageAction("Previous page")
        waitForPage("Page 1 of 3")
    }

    /** A node whose description starts with [description] has the focus. The pen colour's ends in the colour. */
    private fun focused(description: String) = compose.onAllNodes(
        SemanticsMatcher("starts with $description") {
            SemanticsProperties.ContentDescription in it.config &&
                it.config[SemanticsProperties.ContentDescription].any { d: String -> d.startsWith(description) }
        } and SemanticsMatcher.expectValue(SemanticsProperties.Focused, true),
    ).fetchSemanticsNodes().isNotEmpty()

    /** Tab until [description] has the focus. */
    private fun tabTo(description: String) {
        repeat(10) {
            if (focused(description)) return
            press(KeyEvent.KEYCODE_TAB)
        }
        assertTrue("$description focused", focused(description))
    }

    @Test
    fun pedalsStillTurnAfterAnnotateIsPressedWithTheKeyboard() {
        tabTo("Annotate")
        press(KeyEvent.KEYCODE_ENTER) // The focused button goes, and the focus with it.
        compose.waitUntil(
            5_000,
        ) {
            compose.onAllNodesWithContentDescription(
                "Pen colour",
                substring = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }
        press(KeyEvent.KEYCODE_PAGE_DOWN)
        waitForPage("Page 2 of 3")
    }

    @Test
    fun spaceTurnsThePageEvenWithAToolbarButtonFocused() {
        compose.onNodeWithContentDescription("Annotate").performClick()
        compose.waitUntil(
            5_000,
        ) {
            compose.onAllNodesWithContentDescription(
                "Pen colour",
                substring = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }
        tabTo("Pen colour")
        press(KeyEvent.KEYCODE_SPACE)
        waitForPage("Page 2 of 3")
    }

    @Test
    fun backLeavesAnnotatingFirstThenTheScore() {
        compose.onNodeWithContentDescription("Annotate").performClick()
        compose.waitUntil(
            5_000,
        ) {
            compose.onAllNodesWithContentDescription(
                "Pen colour",
                substring = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }

        press(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(
            5_000,
        ) { compose.onAllNodesWithContentDescription("Pen colour", substring = true).fetchSemanticsNodes().isEmpty() }
        assertTrue("still reading", inReader())

        press(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { !inReader() }
        assertFalse("back out of the reader", inReader())
    }

    /**
     * A finger drag from the left edge, as for the back gesture of the system. It uses the input command of the shell,
     * because events that the test injects go only to the window of the app. The gesture of the system never sees them.
     */
    private fun swipeFromTheLeftEdge() {
        val metrics = instrumentation.targetContext.resources.displayMetrics
        val y = metrics.heightPixels / 2
        instrumentation.uiAutomation.executeShellCommand(
            "input touchscreen swipe 1 $y ${metrics.widthPixels / 2} $y 300",
        ).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() } // Until the swipe is done.
        // Then the system shows its bars or goes Back, in its own time. Nothing in the app tells when the bars show.
        Thread.sleep(1500)
        compose.waitForIdle()
    }

    @Test
    fun anEdgeSwipeWhileAnnotatingDrawsInsteadOfGoingBack() {
        compose.onNodeWithContentDescription("Annotate").performClick()
        compose.waitUntil(
            5_000,
        ) {
            compose.onAllNodesWithContentDescription(
                "Pen colour",
                substring = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }
        // The score's key and stored strokes load before a finger can draw.
        compose.waitUntil(
            10_000,
        ) { compose.onAllNodes(SemanticsMatcher.keyIsDefined(InkReady)).fetchSemanticsNodes().isNotEmpty() }
        // Twice: in the reader's immersive mode the first edge swipe only shows the system bars.
        swipeFromTheLeftEdge()
        swipeFromTheLeftEdge()
        assertTrue(
            "still annotating",
            compose.onAllNodesWithContentDescription("Pen colour", substring = true).fetchSemanticsNodes().isNotEmpty(),
        )
        assertTrue("still reading", inReader())
    }

    @Test
    fun anEdgeSwipeWhileReadingStillGoesBack() {
        // With three-button navigation, an edge swipe is not Back. There is nothing to keep.
        val res = instrumentation.targetContext.resources
        val mode = res.getIdentifier(
            "config_navBarInteractionMode",
            "integer",
            "android",
        ).takeIf { it != 0 }?.let(res::getInteger)
        assumeTrue("needs gesture navigation, is in mode $mode", mode == 2)
        swipeFromTheLeftEdge() // Shows the system bars,
        swipeFromTheLeftEdge() // then goes Back.
        compose.waitUntil(5_000) { !inReader() }
    }

    /** On the right half, where a tap turns forward. Through the system, as the bars come only from a real swipe. */
    @Test
    fun aSwipeDownFromTheTopShowsTheBarsAndDoesNotTurn() {
        val metrics = instrumentation.targetContext.resources.displayMetrics
        val x = metrics.widthPixels * 3 / 4
        instrumentation.uiAutomation.executeShellCommand(
            "input touchscreen swipe $x 1 $x ${metrics.heightPixels / 2} 300",
        ).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
        Thread.sleep(1000) // A turn that would come.
        compose.waitForIdle()
        assertTrue("still on page 1", showing("Page 1 of 3"))
        assertTrue("still reading", inReader())
    }

    /** The score again, with [taps]: the reader reads its settings when it opens. */
    private fun reopenWith(taps: TapTurns) {
        runBlocking { settings.setTapTurns(taps) }
        compose.runOnUiThread {
            nav.popBackStack()
            nav.navigate(Reader(score))
        }
        compose.waitForIdle()
        waitForPage("Page 1 of 3")
    }

    private fun tapAt(x: Float) = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
        .performTouchInput { click(Offset(width * x, height / 2f)) }

    /** The pedal after the tap: on page 2, not 3, the tap did not turn. */
    private fun pedalShowsTheTapDidNotTurn() {
        press(KeyEvent.KEYCODE_PAGE_DOWN)
        waitForPage("Page 2 of 3")
        compose.waitForIdle()
        assertTrue("the tap turned too", showing("Page 2 of 3"))
    }

    /** #121: with taps at the edges, a tap on the notes in the middle does not turn. A tap near the edge does. */
    @Test
    fun withEdgesATapInTheMiddleDoesNotTurn() {
        reopenWith(TapTurns.EDGES)
        tapAt(0.7f)
        pedalShowsTheTapDidNotTurn()
        tapAt(0.3f) // On page 2: with the halves, this would turn back.
        compose.waitForIdle()
        assertTrue("a tap in the left middle turned", showing("Page 2 of 3"))
        tapAt(0.98f)
        waitForPage("Page 3 of 3")
        tapAt(0.02f)
        waitForPage("Page 2 of 3")
    }

    /** #121: with taps off, no tap turns. The pedal and a swipe still do. */
    @Test
    fun withTapsOffOnlyThePedalAndASwipeTurn() {
        reopenWith(TapTurns.OFF)
        tapAt(0.98f)
        pedalShowsTheTapDidNotTurn()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)).performTouchInput {
            swipe(Offset(width * 0.75f, height / 2f), Offset(width * 0.25f, height / 2f), 200)
        }
        waitForPage("Page 3 of 3")
    }

    /** Each swipe ends on the half that a tap would turn the other way. The direction counts, not where I lift. */
    @Test
    fun aSidewaysSwipeTurnsByItsDirection() {
        val reader = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
        reader.performTouchInput { swipe(Offset(width * 0.75f, height / 2f), Offset(width * 0.25f, height / 2f), 200) }
        waitForPage("Page 2 of 3")
        reader.performTouchInput { swipe(Offset(width * 0.25f, height / 2f), Offset(width * 0.75f, height / 2f), 200) }
        waitForPage("Page 1 of 3")
    }

    /** A hurried tap on the right half that slides to the right is still a tap forward, not a swipe back. */
    @Test
    fun aTapThatSlidesALittleStillTurnsByItsHalf() {
        val reader = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
        reader.performTouchInput {
            swipe(Offset(width * 0.75f, height / 2f), Offset(width * 0.75f + 30.dp.toPx(), height / 2f), 100)
        }
        waitForPage("Page 2 of 3")
    }

    /** In immersive mode the first edge swipe only shows the bars. It is no swipe back to the page before. */
    @Test
    fun theFirstEdgeSwipeShowsTheBarsAndDoesNotTurn() {
        val res = instrumentation.targetContext.resources
        val mode = res.getIdentifier(
            "config_navBarInteractionMode",
            "integer",
            "android",
        ).takeIf { it != 0 }?.let(res::getInteger)
        assumeTrue("needs gesture navigation, is in mode $mode", mode == 2)
        press(KeyEvent.KEYCODE_PAGE_DOWN)
        waitForPage("Page 2 of 3")
        swipeFromTheLeftEdge()
        assertTrue("still on page 2", showing("Page 2 of 3"))
        assertTrue("still reading", inReader())
    }

    @Test
    fun penAndSymbolTargetsAreAtLeast48dp() {
        compose.onNodeWithContentDescription("Annotate").performClick()
        compose.waitUntil(
            5_000,
        ) {
            compose.onAllNodesWithContentDescription(
                "Pen colour",
                substring = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(
            "Pen colour",
            substring = true,
        ).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

        compose.onNodeWithContentDescription("Symbols").performClick()
        compose.waitForIdle()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
            .fetchSemanticsNodes()
            .forEach {
                assertTrue(
                    "${it.config} is ${it.size}",
                    it.size.width >= 48 * it.layoutInfo.density.density - 0.5f,
                )
            }
    }
}
