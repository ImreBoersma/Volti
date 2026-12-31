package nl.imreboersma.volti.ui

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.annotate.PAGE_WIDTH
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.setLinesView
import nl.imreboersma.volti.db.VoltiDatabase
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

/** The system-by-system view (M19): a part line by line, large, and the pedal goes on a screenful at a time. */
@RunWith(AndroidJUnit4::class)
class LinesViewTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var nav: NavHostController
    private lateinit var score: Reader
    private lateinit var scoreKey: String

    @After
    fun forgetTheView() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ReaderSettingsStore(context).setLinesView(score.uri, false)
        VoltiDatabase.get(context).openHelper.writableDatabase
            .run {
                execSQL("DELETE FROM annotation_jump WHERE id = 'lines-test'")
                execSQL("DELETE FROM line_borders")
            }
    }

    /** Pages in portrait, with [staves] on each. */
    private fun part(staves: List<Int>): Reader {
        val file = File(tmp.root, "score.pdf")
        val doc = PdfDocument()
        val ink = Paint().apply { color = Color.BLACK }
        staves.forEachIndexed { i, count ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            repeat(count) { staff ->
                repeat(5) { line ->
                    val y = 60f + staff * 75f + line * 6f
                    page.canvas.drawRect(40f, y, 555f, y + 1f, ink)
                }
            }
            doc.finishPage(page)
        }
        file.outputStream().use(doc::writeTo)
        doc.close()
        val md5 = MessageDigest.getInstance("MD5").digest(file.readBytes())
        scoreKey = "local:" + md5.joinToString("") { "%02x".format(it) }
        return Reader(Uri.fromFile(file).toString())
    }

    /** A jump from the middle staff line of [from] to that of [to], each a page and a staff from 0. */
    private fun jump(from: Pair<Int, Int>, to: Pair<Int, Int>) {
        fun down(staff: Int) = (60f + staff * 75f + 12f) * PAGE_WIDTH / 595f
        VoltiDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext).openHelper.writableDatabase
            .execSQL(
                "INSERT INTO annotation_jump(id, scoreKey, fromPage, fromX, fromY, toPage, toX, toY, color) " +
                    "VALUES ('lines-test', ?, ?, 500, ?, ?, 500, ?, 0)",
                arrayOf<Any>(scoreKey, from.first, down(from.second), to.first, down(to.second)),
            )
    }

    private fun open(window: DpSize, staves: List<Int> = listOf(10, 3), before: () -> Unit = {}) {
        score = part(staves)
        before()
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(window)) {
                nav = rememberNavController()
                VoltiTheme { VoltiApp(nav) }
            }
        }
        compose.runOnUiThread { nav.navigate(score) }
        compose.waitUntil(10_000) { compose.onAllNodes(wholePage).fetchSemanticsNodes().isNotEmpty() }
    }

    private val wholePage = SemanticsMatcher("a whole page") { node ->
        node.config.getOrNull(SemanticsProperties.StateDescription).orEmpty().startsWith("Page")
    }

    private val line = SemanticsMatcher("a line of the part") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("Line ") }
    }

    private fun lines() = compose.onAllNodes(line).fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.ContentDescription].single() }

    private fun showLines() {
        compose.onNodeWithContentDescription("Show the lines large").performClick()
        compose.waitUntil(10_000) { lines().isNotEmpty() }
    }

    private fun pedal(key: Int) {
        val before = lines()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        // At an end of the score nothing changes: give the turn its time.
        runCatching { compose.waitUntil(3_000) { lines() != before } }
    }

    private val all = (1..10).map { "Line $it of page 1" } + (1..3).map { "Line $it of page 2" }

    /** Forward to the end and back to the start: every line once, in order, with the last one repeated. */
    private fun goThroughEveryLine() {
        val width = compose.onRoot().fetchSemanticsNode().size.width
        val screens = mutableListOf(lines())
        repeat(all.size) {
            pedal(KeyEvent.KEYCODE_PAGE_DOWN)
            if (lines() != screens.last()) screens += lines()
        }
        val widest = compose.onAllNodes(line).fetchSemanticsNodes().maxOf { it.size.width }
        assertEquals("$screens", all, screens.flatten().distinct())
        assertTrue("more than one screen: $screens", screens.size > 1)
        screens.zipWithNext().forEach { (one, next) ->
            if (one.size > 1) assertEquals("the last line again: $screens", one.last(), next.first())
        }
        // The page is 595 points wide and its staves 515: a line across the screen is far larger than on a whole page.
        assertTrue("as wide as the screen: $widest of $width", widest >= width * 0.95f)

        repeat(all.size) { pedal(KeyEvent.KEYCODE_PAGE_UP) }
        assertEquals(screens.first(), lines())
    }

    @Test
    fun inLandscapeThePedalGoesThroughEveryLine() {
        open(DpSize(1000.dp, 600.dp))
        showLines()
        goThroughEveryLine()
    }

    @Test
    fun inPortraitThePedalGoesThroughEveryLine() {
        open(DpSize(500.dp, 800.dp))
        showLines()
        goThroughEveryLine()
    }

    @Test
    fun aPageWithoutLinesShowsWhole() {
        open(DpSize(500.dp, 800.dp), listOf(0, 3))
        showLines()
        assertEquals("Line 1 of page 1", lines().first())
        pedal(KeyEvent.KEYCODE_PAGE_DOWN)
        assertEquals((1..3).map { "Line $it of page 2" }, lines().takeLast(3))
    }

    private fun assertScreen(first: String, last: String) =
        assertEquals(first to last, lines().first() to lines().last())

    @Test
    fun aJumpCutsTheScreenAtItsLineAndLandsOnTheTargetLine() {
        open(DpSize(1000.dp, 600.dp)) { jump(from = 0 to 2, to = 1 to 1) }
        showLines()
        compose.waitUntil(10_000) { lines().last() == "Line 3 of page 1" } // The jumps load after the part.

        pedal(KeyEvent.KEYCODE_PAGE_DOWN)
        assertScreen("Line 2 of page 2", "Line 3 of page 2")
        pedal(KeyEvent.KEYCODE_PAGE_UP) // Back right after the jump.
        assertScreen("Line 1 of page 1", "Line 3 of page 1")
    }

    @Test
    fun aJumpBackOnThePageIsTakenOnce() {
        open(DpSize(1000.dp, 600.dp)) { jump(from = 0 to 5, to = 0 to 1) }
        showLines()
        pedal(KeyEvent.KEYCODE_PAGE_DOWN)
        compose.waitUntil(10_000) { lines().last() == "Line 6 of page 1" }

        pedal(KeyEvent.KEYCODE_PAGE_DOWN)
        assertScreen("Line 2 of page 1", "Line 4 of page 1")
        pedal(KeyEvent.KEYCODE_PAGE_DOWN)
        assertScreen("Line 4 of page 1", "Line 6 of page 1")
        pedal(KeyEvent.KEYCODE_PAGE_DOWN) // The second time through, I play on.
        assertScreen("Line 6 of page 1", "Line 8 of page 1")
    }

    private fun exists(label: String) =
        compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()

    /** How many borders the correction shows. */
    private fun borders(): Int {
        compose.waitUntil(10_000) { exists("Border 1") }
        return (1..20).count { exists("Border $it") }
    }

    private fun correct() {
        compose.waitUntil(10_000) { exists("Correct the lines") }
        compose.onNodeWithContentDescription("Correct the lines").performClick()
    }

    private fun reopen() {
        compose.runOnUiThread { nav.popBackStack() }
        compose.waitUntil(10_000) { lines().isEmpty() }
        compose.runOnUiThread { nav.navigate(score) }
        compose.waitUntil(10_000) { lines().isNotEmpty() }
    }

    @Test
    fun iRemoveAddAndMoveABorderAndItStays() {
        open(DpSize(500.dp, 800.dp), listOf(10))
        showLines()
        correct()
        assertEquals("a top, a bottom and 9 between 10 lines", 11, borders())

        compose.onNodeWithContentDescription("Remove border 2").performClick()
        compose.waitUntil(10_000) { !exists("Border 11") }
        compose.onNodeWithText("Done").performClick()
        compose.waitUntil(10_000) { lines().isNotEmpty() }
        reopen()
        correct()
        assertEquals(10, borders())

        // Below the last border is no line yet: a tap there makes one.
        val last = compose.onNodeWithContentDescription("Border 10").fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput { click(Offset(width / 2f, last.center.y + 40.dp.toPx())) }
        compose.waitUntil(10_000) { exists("Border 11") }

        fun top() = compose.onNodeWithContentDescription("Border 1").fetchSemanticsNode().boundsInRoot.center.y
        val before = top()
        compose.onNodeWithContentDescription("Border 1").performTouchInput { swipeUp(centerY, centerY - 30.dp.toPx()) }
        compose.waitUntil(10_000) { top() < before }

        compose.onNodeWithText("Find the lines again").performClick()
        compose.waitUntil(10_000) { kotlin.math.abs(top() - before) < 2f }
        assertEquals(11, borders())
    }

    @Test
    fun bordersOfAnotherVersionOfTheFileDoNotCount() {
        open(DpSize(500.dp, 800.dp), listOf(10)) {
            VoltiDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext).openHelper.writableDatabase
                .execSQL("INSERT INTO line_borders VALUES (?, 'old', 0, '0.1,0.9')", arrayOf<Any>(scoreKey))
        }
        showLines()
        correct()
        assertEquals(11, borders())
    }

    @Test
    fun thePartKeepsTheViewUntilITurnItOff() {
        open(DpSize(1000.dp, 600.dp))
        showLines()
        compose.runOnUiThread { nav.popBackStack() }
        compose.waitUntil(10_000) { lines().isEmpty() }
        compose.runOnUiThread { nav.navigate(score) }
        compose.waitUntil(10_000) { lines().isNotEmpty() }

        compose.onNodeWithContentDescription("Show whole pages").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(wholePage).fetchSemanticsNodes().isNotEmpty() }
    }
}
