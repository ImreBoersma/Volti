package nl.imreboersma.volti.annotate

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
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

/** #118: I choose in Settings where the toolbar is: at the bottom, the left or the right of the screen. */
@RunWith(AndroidJUnit4::class)
class ToolbarPlaceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var nav: NavHostController
    private val settings = ReaderSettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
    private val before = runBlocking { settings.settings.first().toolbarPlace }

    @After
    fun putBack() = runBlocking { settings.setToolbarPlace(before) }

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

    /**
     * Opens a score with the toolbar at [place], starts to annotate and opens the symbols. Gives where Done, the rubber
     * and the first symbol are.
     */
    private fun toolbarAt(place: ToolbarPlace, direction: LayoutDirection = LayoutDirection.Ltr) = run {
        runBlocking { settings.setToolbarPlace(place) }
        val file = File(tmp.root, "score.pdf")
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        page.canvas.drawRect(100f, 100f, 495f, 300f, Paint().apply { color = Color.BLACK })
        doc.finishPage(page)
        file.outputStream().use(doc::writeTo)
        doc.close()
        compose.setContent {
            nav = rememberNavController()
            CompositionLocalProvider(LocalLayoutDirection provides direction) { VoltiTheme { VoltiApp(nav) } }
        }
        compose.runOnUiThread { nav.navigate(Reader(Uri.fromFile(file).toString())) }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription("Annotate").fetchSemanticsNodes().isNotEmpty()
        }
        while (compose.onAllNodesWithContentDescription("Done").fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithContentDescription("Annotate").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithContentDescription("Symbols").performClick()
        compose.waitForIdle()
        listOf("Done", "Eraser", "Fermata").map { compose.onNodeWithContentDescription(it).getBoundsInRoot() }
    }
}
