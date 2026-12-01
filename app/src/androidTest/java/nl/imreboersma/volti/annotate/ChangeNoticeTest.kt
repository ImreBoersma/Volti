package nl.imreboersma.volti.annotate

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.fileKey
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

/** A part that changed under my marks says so over the music, until I play on. */
@RunWith(AndroidJUnit4::class)
class ChangeNoticeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val tmp = TemporaryFolder()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val db = VoltiDatabase.get(instrumentation.targetContext)
    private val settings = ReaderSettingsStore(instrumentation.targetContext)
    private var halfPageTurns = false
    private lateinit var nav: NavHostController
    private val fileId = "changed-" + System.nanoTime()

    @Before
    fun openAChangedPart() {
        halfPageTurns = runBlocking { settings.settings.first() }.halfPageTurns
        runBlocking { settings.setHalfPageTurns(false) }
        val file = File(tmp.root, "score.pdf")
        PdfDocument().apply {
            repeat(2) { i ->
                val page = startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
                page.canvas.drawRect(100f, 100f, 300f, 300f, Paint().apply { color = Color.BLACK })
                finishPage(page)
            }
            file.outputStream().use(::writeTo)
            close()
        }
        runBlocking {
            val ensemble = db.ensembles().add(Ensemble(name = "Change notice test", instrument = "Horn"))
            val now = "1".repeat(32)
            db.files().save(
                listOf(
                    EnsembleFile(
                        ensemble, fileId, null, "Farandole.pdf", emptyList(), now, 1, localMd5 = now, seenMd5 = now,
                        previousMd5 = "2".repeat(32),
                    ),
                ),
            )
            // A mark from before: that is what may no longer fit.
            db.annotations().addSymbols(listOf(AnnotationSymbol("s-$fileId", fileKey(fileId), 0, "Fermata", 1f, 1f, 0)))
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        compose.runOnUiThread { nav.navigate(Reader(Uri.fromFile(file).toString(), scoreKey = fileKey(fileId))) }
        compose.waitUntil(10_000) { showing("Page 1 of 2") }
        // Keys go to the window with the focus: on a slow emulator the page shows before the window has it.
        compose.waitUntil(10_000) { compose.activity.hasWindowFocus() }
    }

    @After
    fun clean() = runBlocking {
        db.annotations().removeScore(fileKey(fileId))
        db.ensembles().all().first().filter { it.name == "Change notice test" }.forEach { db.ensembles().remove(it) }
        settings.setHalfPageTurns(halfPageTurns)
    }

    private fun showing(description: String) = compose.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, description),
    ).fetchSemanticsNodes().isNotEmpty()

    private fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theNoticeGoesWhenITurnThePage() {
        compose.waitUntil(10_000) { shows("Keep my marks") }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_PAGE_DOWN) // The pedal.
        compose.waitUntil(10_000) { showing("Page 2 of 2") }
        compose.waitUntil(5_000) { !shows("Keep my marks") }
        assertTrue("gone, not only hidden for a moment", !shows("Show the previous version"))
    }
}
