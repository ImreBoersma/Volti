package nl.imreboersma.volti.ui

import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.format.DateFormat
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.util.Calendar

/** #107: the reader hides the system bars. It shows the time and the battery, unless I turn it off. */
@RunWith(AndroidJUnit4::class)
class TimeAndBatteryTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var nav: NavHostController
    private lateinit var settings: ReaderSettingsStore
    private var before = true

    @Before
    fun keep() = runBlocking {
        settings = ReaderSettingsStore(compose.activity)
        before = settings.settings.first().timeAndBattery
    }

    @After
    fun putBack() = runBlocking { settings.setTimeAndBattery(before) }

    private val reader = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Page 1 of 1")

    /** The line, whatever the battery is now: a charging tablet changes it between two reads. */
    private val line = SemanticsMatcher("the time and the battery") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { Regex(" · \\d{1,3}%$").containsMatchIn(it) }
    }

    private fun openReader() {
        val file = File(tmp.root, "score.pdf")
        val doc = PdfDocument()
        doc.finishPage(doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create()))
        file.outputStream().use(doc::writeTo)
        doc.close()
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(Reader(Uri.fromFile(file).toString())) }
        compose.waitUntil(10_000) { compose.onAllNodes(reader).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    @Test
    fun theReaderShowsTheTimeAndTheBattery() {
        runBlocking { settings.setTimeAndBattery(true) }
        openReader()
        compose.onNode(line).assertExists()
    }

    /** On stage the bars are hidden: the line is at the very top. Only a cutout or a bar that shows moves it down. */
    @Test
    fun theLineIsAtTheTop() {
        runBlocking { settings.setTimeAndBattery(true) }
        openReader()
        val margin = with(compose.density) { 4.dp.roundToPx() }.toFloat()
        val taken = WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()
        compose.waitUntil(5_000) {
            val inset = compose.activity.window.decorView.rootWindowInsets.getInsets(taken).top
            compose.onNode(line).fetchSemanticsNode().boundsInRoot.top == inset + margin
        }
    }

    @Test
    fun offShowsNothing() {
        runBlocking { settings.setTimeAndBattery(false) }
        openReader()
        compose.onNode(line).assertDoesNotExist()
    }

    /** The next minute shows without a touch, in the 12 or 24 hour format of the system. */
    @Test
    fun theNextMinuteShows() {
        val five = Calendar.getInstance().apply { set(2026, 11, 22, 14, 5, 0) }.timeInMillis
        var now by mutableLongStateOf(five)
        compose.setContent { VoltiTheme { TimeAndBattery(now = now) } }
        val format = DateFormat.getTimeFormat(compose.activity)
        compose.onNodeWithText(format.format(five), substring = true).assertExists()
        now = five + 60_000
        compose.onNodeWithText(format.format(now), substring = true).assertExists()
    }
}
