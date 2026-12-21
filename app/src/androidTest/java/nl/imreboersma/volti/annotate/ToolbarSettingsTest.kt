package nl.imreboersma.volti.annotate

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.data.Choice
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.ToolbarPlace
import nl.imreboersma.volti.data.ToolbarTool
import nl.imreboersma.volti.data.inOrder
import nl.imreboersma.volti.data.shownItems
import nl.imreboersma.volti.data.stored
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.SettingsScreen
import nl.imreboersma.volti.ui.openSettingsSection
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs

/**
 * #118: I choose in Settings where the toolbar is: at the bottom, the left or the right of the screen. #119: which
 * tools it has, in my order.
 */
@RunWith(AndroidJUnit4::class)
class ToolbarSettingsTest {
    private companion object {
        const val DRAG_STEPS = 10
        val HANDLE = 36.dp
    }

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val marks = StandardMarkChoices()

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var nav: NavHostController
    private val db = VoltiDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private val settings = ReaderSettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
    private val before = runBlocking { settings.settings.first() }

    @After
    fun putBack() = runBlocking {
        settings.setToolbarPlace(before.toolbarPlace)
        settings.setToolbarTools(before.toolbarTools)
        settings.setInverted(before.inverted)
    }

    @Test
    fun settingsPutsTheToolbarAtTheLeft() {
        runBlocking { settings.setToolbarPlace(ToolbarPlace.BOTTOM) }
        compose.setContent { VoltiTheme { SettingsScreen(onBack = {}) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Marks")).fetchSemanticsNodes().isNotEmpty() }
        compose.openSettingsSection("Marks")
        compose.onNode(hasText("Toolbar")).performClick()
        compose.onNode(hasText("Left")).performClick()
        compose.waitUntil(5_000) { runBlocking { settings.settings.first().toolbarPlace } == ToolbarPlace.LEFT }
    }

    @Test
    fun atTheLeftItIsAColumnAlongTheEdgeWithTheSymbolsBesideIt() {
        val (done, eraser, symbol) = toolbarAt(ToolbarPlace.LEFT)
        val width = compose.onRoot().getBoundsInRoot().right
        assertTrue("at the left edge: $done", done.right < width / 4)
        assertEquals("above each other", done.left.value, eraser.left.value, 1f)
        assertTrue("the symbols at its right: $symbol", symbol.left > done.right)
    }

    @Test
    fun atTheRightItIsAColumnAlongTheEdgeWithTheSymbolsBesideIt() {
        val (done, eraser, symbol) = toolbarAt(ToolbarPlace.RIGHT)
        val width = compose.onRoot().getBoundsInRoot().right
        assertTrue("at the right edge: $done", done.left > width * 3 / 4)
        assertEquals("above each other", done.left.value, eraser.left.value, 1f)
        assertTrue("the symbols at its left: $symbol", symbol.right < done.left)
    }

    /** In a language that reads from right to left, the left is still the left of the screen. */
    @Test
    fun theLeftIsTheLeftAlsoFromRightToLeft() {
        val (done) = toolbarAt(ToolbarPlace.LEFT, LayoutDirection.Rtl)
        assertTrue("at the left edge: $done", done.right < compose.onRoot().getBoundsInRoot().right / 4)
    }

    @Test
    fun aHiddenToolIsNotThereAndTheToolsAreInMyOrder() {
        // Only in the store, as Settings left it. A new reader (and its ViewModel) reads it from there when it opens.
        annotate(tools = "UNDO,ERASER,PEN,-HIGHLIGHTER,TEXT,SYMBOLS")
        assertTrue(
            "no highlighter",
            compose.onAllNodesWithContentDescription("Highlighter").fetchSemanticsNodes().isEmpty(),
        )
        // Line by line, where the toolbar takes two lines, as on a phone.
        val places = listOf("Undo", "Eraser", "Pen colour", "Text", "Symbols", "Done").map {
            compose.onNode(
                hasContentDescription(it, substring = true),
            ).getBoundsInRoot().let { b -> b.top.value to b.left.value }
        }
        assertEquals(
            "in my order, Done last: $places",
            places.sortedWith(compareBy({ it.first }, { it.second })),
            places,
        )
    }

    /** Without the pen, I start with the first tool that I kept, and a second tap keeps it. */
    @Test
    fun withoutThePenIStartWithTheFirstToolThatIKept() {
        annotate(tools = "UNDO,-PEN,ERASER,HIGHLIGHTER,TEXT,SYMBOLS")
        compose.onNodeWithContentDescription("Eraser").assertIsSelected()
        compose.onNodeWithContentDescription("Highlighter").performClick()
        compose.onNodeWithContentDescription("Highlighter").performClick()
        compose.onNodeWithContentDescription("Eraser").assertIsSelected()
    }

    /** Symbols first, without the pen: I start with a symbol, and a tap on Symbols opens and closes the choice. */
    @Test
    fun withSymbolsFirstATapOpensTheChoice() {
        annotate(tools = "-PEN,UNDO,SYMBOLS,ERASER,HIGHLIGHTER,TEXT")
        compose.onNodeWithContentDescription("Symbols").assertIsSelected()
        compose.onNodeWithContentDescription("Symbols").performClick()
        compose.waitUntil(
            5_000,
        ) { compose.onAllNodesWithContentDescription("Fermata").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Symbols").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Fermata").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("Symbols").assertIsSelected()
    }

    /** #120: only the colours and the symbols that I keep, in my order. The pen takes the first colour that I keep. */
    @Test
    fun theToolbarShowsOnlyMyColoursAndSymbolsInMyOrder() {
        keep(colors = listOf(PenColor.Blue, PenColor.Red), stamps = listOf(Tool.Jump, Tool.Stamp(Symbol.Fermata)))
        annotate()
        compose.onNode(hasContentDescription("Pen colour, Blue")).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Red").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("no black", compose.onAllNodesWithContentDescription("Black").fetchSemanticsNodes().isEmpty())
        assertTrue("blue before red", left("Blue") < left("Red"))
        compose.onNodeWithContentDescription("Symbols").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription("Fermata").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "no breath mark",
            compose.onAllNodesWithContentDescription("Breath mark").fetchSemanticsNodes().isEmpty(),
        )
        assertTrue("the jump before the fermata", left("Jump") < left("Fermata"))
    }

    /** #120: a mark in a colour that I hid keeps its colour. */
    @Test
    fun aMarkInAColourThatIHidStillShows() {
        keep(colors = listOf(PenColor.Black), stamps = STAMP_TOOLS)
        runBlocking { settings.setInverted(false) } // The green as it is on paper.
        val file = score()
        val key = "local:" + MessageDigest.getInstance("MD5").digest(file.readBytes()).joinToString("") {
            "%02x".format(
                it,
            )
        }
        runBlocking {
            db.annotations().addSymbols(
                listOf(AnnotationSymbol("hidden-green", key, 0, Symbol.FF.name, 297f, 500f, PenColor.Green.argb)),
            )
        }
        try {
            open(file)
            compose.waitUntil(10_000) { greenPixels() > 20 }
        } finally {
            runBlocking { db.annotations().removeSymbols(listOf("hidden-green")) }
        }
    }

    private fun greenPixels(): Int {
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val green = Color.valueOf(PenColor.Green.argb)
        return (0 until image.width step 2).sumOf { x ->
            (0 until image.height step 2).count { y ->
                val c = Color.valueOf(image.getPixel(x, y))
                abs(c.red() - green.red()) + abs(c.green() - green.green()) + abs(c.blue() - green.blue()) < 0.15f
            }
        }
    }

    private fun left(description: String) =
        compose.onNodeWithContentDescription(description).getBoundsInRoot().left.value

    /** Only [colors] and [stamps] show, in that order. */
    private fun keep(colors: List<PenColor>, stamps: List<Tool>) = runBlocking {
        val store = MarkChoicesStore(InstrumentationRegistry.getInstrumentation().targetContext)
        store.changeColors { now -> now.map { it.copy(shown = it.item in colors) }.inOrder(colors) }
        store.changeStamps { now -> now.map { it.copy(shown = it.item in stamps) }.inOrder(stamps) }
    }

    /** #120: in Settings, a tap hides a colour, the last one stays, and a drag or TalkBack moves one. */
    @Test
    fun settingsHidesAndMovesAColour() {
        keep(colors = listOf(PenColor.Black, PenColor.Red), stamps = STAMP_TOOLS)
        compose.setContent { VoltiTheme { SettingsScreen(onBack = {}) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Marks")).fetchSemanticsNodes().isNotEmpty() }
        compose.openSettingsSection("Marks")
        val red = hasText("Red") and hasClickAction()
        compose.onNode(red).performScrollTo().performClick()
        colorsUntil("red hidden") { it.shownItems() == listOf(PenColor.Black) }
        compose.onNode(hasText("Black") and hasClickAction()).assertIsNotEnabled() // The last one stays.
        compose.onNode(red).performClick()
        colorsUntil("red shown") { it.shownItems() == listOf(PenColor.Black, PenColor.Red) }
        // A drag of the handle of Red onto Black.
        // The handle is left of the name, and only for a finger: TalkBack does not see it.
        val black = compose.onNode(hasText("Black") and hasClickAction()).getBoundsInRoot()
        val from = compose.onNode(red).getBoundsInRoot()
        val by = black.left - from.left
        compose.onNode(red).performTouchInput {
            down(Offset(-HANDLE.toPx() / 2, centerY))
            repeat(DRAG_STEPS) { moveBy(Offset(by.toPx() / DRAG_STEPS, 0f)) }
            up()
        }
        colorsUntil("red dragged first") { c -> c.map { it.item }.take(2) == listOf(PenColor.Red, PenColor.Black) }
        // TalkBack: Red one place later again.
        val firstActions = compose.onNode(red).fetchSemanticsNode()
            .config[SemanticsActions.CustomActions].map { it.label }
        assertEquals("the first one only moves later", listOf("Move later"), firstActions)
        val action = compose.onNode(red).fetchSemanticsNode()
            .config[SemanticsActions.CustomActions].first()
        compose.runOnUiThread { action.action() }
        colorsUntil("red moved later") { c -> c.map { it.item }.take(2) == listOf(PenColor.Black, PenColor.Red) }
    }

    private fun colorsUntil(what: String, done: (List<Choice<PenColor>>) -> Boolean) = try {
        compose.waitUntil(5_000) { done(colors()) }
    } catch (e: ComposeTimeoutException) {
        throw AssertionError("$what: ${colors()}", e)
    }

    private fun colors() = runBlocking {
        MarkChoicesStore(InstrumentationRegistry.getInstrumentation().targetContext).choices.first().colors
    }

    @Test
    fun settingsHidesAndMovesAToolAndPutsTheStandardBack() {
        runBlocking { settings.setToolbarTools(ToolbarTool.of(null)) }
        compose.setContent { VoltiTheme { SettingsScreen(onBack = {}) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Marks")).fetchSemanticsNodes().isNotEmpty() }
        compose.openSettingsSection("Marks")
        compose.onNode(hasText("Highlighter") and hasClickAction()).performScrollTo().performClick()
        compose.waitUntil(5_000) { stored() == "PEN,-HIGHLIGHTER,TEXT,SYMBOLS,ERASER,UNDO" }
        compose.onNodeWithContentDescription("Move Undo up").performScrollTo().performClick()
        compose.waitUntil(5_000) { stored() == "PEN,-HIGHLIGHTER,TEXT,SYMBOLS,UNDO,ERASER" }
        compose.onNodeWithContentDescription("Move Pen up").assertIsNotEnabled()
        compose.onNode(hasText("Reset buttons")).performScrollTo().performClick()
        compose.waitUntil(5_000) { stored() == ToolbarTool.of(null).stored() }
    }

    private fun stored() = runBlocking { settings.settings.first().toolbarTools.stored() }

    /**
     * Opens a score with the toolbar at [place], starts to annotate and opens the symbols. Gives where Done, the rubber
     * and the first symbol are.
     */
    private fun toolbarAt(place: ToolbarPlace, direction: LayoutDirection = LayoutDirection.Ltr) = run {
        annotate(place, direction = direction)
        compose.onNodeWithContentDescription("Symbols").performClick()
        compose.waitForIdle()
        listOf("Done", "Eraser", "Fermata").map { compose.onNodeWithContentDescription(it).getBoundsInRoot() }
    }

    /** A score of one page, with a black block where the notes are. */
    private fun score(): File {
        val file = File(tmp.root, "score.pdf")
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        page.canvas.drawRect(100f, 100f, 495f, 300f, Paint().apply { color = Color.BLACK })
        doc.finishPage(page)
        file.outputStream().use(doc::writeTo)
        doc.close()
        return file
    }

    private fun open(file: File, direction: LayoutDirection = LayoutDirection.Ltr) {
        compose.setContent {
            nav = rememberNavController()
            CompositionLocalProvider(LocalLayoutDirection provides direction) { VoltiTheme { VoltiApp(nav) } }
        }
        compose.runOnUiThread { nav.navigate(Reader(Uri.fromFile(file).toString())) }
    }

    /** Opens a score with the toolbar at [place] with [tools] (as stored), and starts to annotate. */
    private fun annotate(
        place: ToolbarPlace = ToolbarPlace.BOTTOM,
        tools: String? = null,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) {
        runBlocking {
            settings.setToolbarPlace(place)
            settings.setToolbarTools(ToolbarTool.of(tools))
        }
        open(score(), direction)
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription("Annotate").fetchSemanticsNodes().isNotEmpty()
        }
        while (compose.onAllNodesWithContentDescription("Done").fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithContentDescription("Annotate").performClick()
            compose.waitForIdle()
        }
    }
}
