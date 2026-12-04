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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.fileKey
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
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

    /** This test's own: a previous version another test left on the device is not this one's. */
    private val previousMd5 = "%032x".format(System.nanoTime())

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
                        previousMd5 = previousMd5,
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

    /** The previous version's PDF on the device, as before a restore: [file] stands in for it. */
    private fun previousHere(): File = Syncer.get(instrumentation.targetContext).fileFor(previousMd5).also {
        it.parentFile?.mkdirs()
        File(tmp.root, "score.pdf").copyTo(it, overwrite = true)
    }

    @Test
    fun onThePreviousVersionBackGoesToTheNewOne() {
        val previous = previousHere()
        try {
            // Opened again. Volti checks whether the previous version is here when the part opens.
            compose.runOnUiThread {
                nav.popBackStack()
                nav.navigate(Reader(Uri.fromFile(File(tmp.root, "score.pdf")).toString(), scoreKey = fileKey(fileId)))
            }
            compose.waitUntil(10_000) { shows("Show the previous version") }
            compose.onNodeWithText("Show the previous version").performClick()
            compose.waitUntil(
                10_000,
            ) { shows("The previous version, to compare your marks with. Back goes to the new one.") }
            assertTrue("no toolbar: the previous version is to look at only", !shows("Done"))
            fun readers() = nav.currentBackStack.value.count { it.destination.hasRoute(Reader::class) }
            assertEquals("the previous version over the new one", 2, readers())
            // Back, as every Back key and gesture gives it: not a key, which needs the window's focus.
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitUntil(10_000) { readers() == 1 }
        } finally {
            previous.delete()
        }
    }

    @Test
    fun withoutThePreviousVersionThereIsNothingToCompare() {
        // Restored from a backup. Volti knows the change, but the previous version's PDF is not on this device.
        compose.waitUntil(10_000) { shows("Keep my marks") }
        assertTrue("no way to a file that isn't there", !shows("Show the previous version"))
    }
}
