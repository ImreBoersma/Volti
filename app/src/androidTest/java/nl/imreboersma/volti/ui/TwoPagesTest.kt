package nl.imreboersma.volti.ui

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.data.ReaderSettings
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

/** A tablet on its side shows two pages side by side, and a turn goes on two. A phone on its side shows one. */
@RunWith(AndroidJUnit4::class)
class TwoPagesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var nav: NavHostController
    private lateinit var settings: ReaderSettingsStore
    private lateinit var before: ReaderSettings
    private var window by mutableStateOf(TABLET_ON_ITS_SIDE)

    @Before
    fun setUp() {
        settings = ReaderSettingsStore(compose.activity)
        before = runBlocking { settings.settings.first() }
        runBlocking {
            settings.setHalfPageTurns(false)
            settings.setTwoPages(true)
            settings.setInverted(false) // The black of the pages is checked on screen.
        }
    }

    @After
    fun restoreSettings() = runBlocking {
        settings.setHalfPageTurns(before.halfPageTurns)
        settings.setTwoPages(before.twoPages)
        settings.setInverted(before.inverted)
    }

    /** A score of five pages, each a different shape of black, opened in a window of [window]'s size. */
    private fun open() {
        val file = File(tmp.root, "score.pdf")
        val doc = PdfDocument()
        repeat(5) { i ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            page.canvas.drawRect(100f, 100f, 200f + 50f * i, 300f, Paint().apply { color = Color.BLACK })
            doc.finishPage(page)
        }
        file.outputStream().use(doc::writeTo)
        doc.close()
        compose.setContent {
            nav = rememberNavController()
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(window)) {
                VoltiTheme { VoltiApp(nav) }
            }
        }
        compose.runOnUiThread { nav.navigate(Reader(Uri.fromFile(file).toString())) }
    }

    private fun shows(description: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, description))
            .fetchSemanticsNodes().isNotEmpty()
    }

    /** A tap with a finger: on the right half a turn forward, on the left half back. */
    private fun tap(forward: Boolean) {
        val reader = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
        reader.performTouchInput { click(Offset(if (forward) width * 0.75f else width * 0.25f, height / 2f)) }
    }

    @Test
    fun aTurnGoesOnTwoPages() {
        open()
        shows("Pages 1 and 2 of 5")
        tap(forward = true)
        shows("Pages 3 and 4 of 5")
        tap(forward = true)
        shows("Page 5 of 5") // The last of an odd number of pages, alone on the left.
        // Its black block is all in the left half. Centred, the block would cross the middle.
        val image = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
            .captureToImage().asAndroidBitmap()
        val black = (0 until image.width step 2).filter { x ->
            (0 until image.height step 8).any { y -> image.getPixel(x, y) == android.graphics.Color.BLACK }
        }
        assertTrue("page 5 shows", black.isNotEmpty())
        assertTrue("on the left, where it was", black.last() < image.width / 2)
        tap(forward = false)
        shows("Pages 3 and 4 of 5")
    }

    /** The check of #94: the left page turns first, then the right. Back shows the whole pair before. */
    @Test
    fun withHalfTurnsTheLeftPageTurnsFirst() {
        runBlocking { settings.setHalfPageTurns(true) }
        open()
        shows("Pages 1 and 2 of 5")
        tap(forward = true)
        shows("Pages 3 and 2 of 5")
        tap(forward = true)
        shows("Pages 3 and 4 of 5")
        tap(forward = true)
        shows("Pages 5 and 4 of 5")
        tap(forward = true)
        shows("Page 5 of 5")
        tap(forward = false)
        shows("Pages 3 and 4 of 5")
        tap(forward = true)
        shows("Pages 5 and 4 of 5")
        tap(forward = false)
        shows("Pages 3 and 4 of 5")
    }

    @Test
    fun uprightIsOnePage() {
        window = TABLET_UPRIGHT
        open()
        shows("Page 1 of 5")
    }

    @Test
    fun aPhoneOnItsSideIsOnePage() {
        window = PHONE_ON_ITS_SIDE
        open()
        shows("Page 1 of 5")
    }

    @Test
    fun theSwitchOffIsOnePage() {
        runBlocking { settings.setTwoPages(false) }
        open()
        shows("Page 1 of 5")
    }

    /** Turning the tablet keeps my place: the page I read is the left one of the two, and the one shown upright. */
    @Test
    fun turningTheTabletKeepsMyPlace() {
        window = TABLET_UPRIGHT
        open()
        shows("Page 1 of 5")
        tap(forward = true)
        shows("Page 2 of 5")
        window = TABLET_ON_ITS_SIDE
        shows("Pages 2 and 3 of 5")
        window = TABLET_UPRIGHT
        shows("Page 2 of 5")
    }

    private companion object {
        val TABLET_ON_ITS_SIDE = DpSize(1280.dp, 800.dp)
        val TABLET_UPRIGHT = DpSize(800.dp, 1280.dp)
        val PHONE_ON_ITS_SIDE = DpSize(870.dp, 400.dp)
    }
}
