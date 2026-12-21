package nl.imreboersma.volti.ui

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.EnsembleFiles
import nl.imreboersma.volti.Parts
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.SetlistPieces
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.fileKey
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.setlist.PieceKey
import nl.imreboersma.volti.setlist.Setlist
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID

/** In a rehearsal I go from one piece to the next through the title at the top of the reader, not through Back. */
@RunWith(AndroidJUnit4::class)
class ReaderPiecesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = VoltiDatabase.get(context)
    private lateinit var nav: NavHostController

    /** A part of one page, on the device as an ensemble file is: by its md5. */
    private fun part(ensembleId: Long, id: String, name: String, mine: Boolean = true): EnsembleFile {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        page.canvas.drawRect(100f, 100f, 150f + id.length * 10f, 300f, Paint().apply { color = Color.BLACK })
        doc.finishPage(page)
        val bytes = ByteArrayOutputStream().also { doc.writeTo(it) }.toByteArray()
        doc.close()
        val md5 = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
        Syncer.get(context).fileFor(md5).apply { parentFile?.mkdirs() }.writeBytes(bytes)
        return EnsembleFile(
            ensembleId, id, null, "$name.pdf", emptyList(), md5, bytes.size.toLong(),
            localMd5 = md5,
            mine = mine,
            decided = true,
        )
    }

    private fun ensemble() = runBlocking {
        val id = db.ensembles().add(
            Ensemble(name = ENSEMBLE, instrument = "Horn", folderId = "f" + UUID.randomUUID().toString().take(12)),
        )
        db.files().save(
            listOf(
                part(id, "bolero", "Pavane - Hoorn 3"),
                part(id, "farandole", "Sarabande - Hoorn 3"),
                part(id, "carmen", "Gigue - Trompet 3", mine = false),
            ),
        )
        id
    }

    @After
    fun clean() = runBlocking {
        db.ensembles().all().first().filter { it.name == ENSEMBLE }.forEach { ensemble ->
            db.setlists().forEnsemble(ensemble.id).first().forEach { db.setlists().remove(it.id) }
            Syncer.get(context).remove(ensemble)
        }
    }

    private fun reader() = nav.currentBackStackEntry?.takeIf {
        it.destination.route?.contains("Reader") == true
    }?.toRoute<Reader>()

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun show() = compose.setContent {
        nav = rememberNavController()
        VoltiTheme { VoltiApp(nav) }
    }

    /** The title at the top, then another piece in the list: it opens in place of this one. */
    private fun goTo(title: String, other: String) {
        val titled = hasText(title) and hasClickAction()
        waitFor(titled)
        compose.onNode(titled).performClick()
        val item = hasText(other) and hasClickAction()
        waitFor(item)
        compose.onNode(item).performClick()
    }

    @Test
    fun fromAnEnsembleTheTitleGoesToAnotherOfMyParts() {
        val ensemble = ensemble()
        show()
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Pavane - Hoorn 3").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Pavane - Hoorn 3").performClick()
        compose.waitUntil(10_000) { reader()?.scoreKey == fileKey("bolero") }

        val title = hasText("Pavane") and hasClickAction()
        waitFor(title)
        compose.onNode(title).performClick()
        waitFor(hasText("Sarabande - Hoorn 3") and hasClickAction())
        assertTrue(
            "only my parts in the list",
            compose.onAllNodesWithText("Gigue - Trompet 3").fetchSemanticsNodes().isEmpty(),
        )
        compose.onNode(hasText("Sarabande - Hoorn 3") and hasClickAction()).performClick()

        compose.waitUntil(10_000) { reader()?.scoreKey == fileKey("farandole") }
        assertEquals("still in the ensemble", ensemble, reader()?.ensembleId)
        assertTrue(
            "Back goes to the ensemble, not to the piece before",
            nav.previousBackStackEntry?.destination?.route?.contains("EnsembleFiles") == true,
        )
    }

    /** From my parts, the list holds my parts in the ensemble of the open part. */
    @Test
    fun fromMyPartsTheTitleGoesToAnotherOfMyPartsInItsEnsemble() {
        val ensemble = ensemble()
        show()
        compose.runOnUiThread { nav.navigate(Parts()) }
        waitFor(hasText("Pavane - Hoorn 3"))
        compose.onNodeWithText("Pavane - Hoorn 3").performClick()
        compose.waitUntil(10_000) { reader()?.scoreKey == fileKey("bolero") }
        assertEquals("the ensemble of the part", ensemble, reader()?.ensembleId)

        goTo("Pavane", "Sarabande - Hoorn 3")
        compose.waitUntil(10_000) { reader()?.scoreKey == fileKey("farandole") }
    }

    /** I hit the title by mistake. The pedal still turns: the list closes, and no other part opens. */
    @Test
    fun thePedalClosesTheList() {
        val ensemble = ensemble()
        show()
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        waitFor(hasText("Pavane - Hoorn 3"))
        compose.onNodeWithText("Pavane - Hoorn 3").performClick()
        compose.waitUntil(10_000) { reader()?.scoreKey == fileKey("bolero") }
        val title = hasText("Pavane") and hasClickAction()
        waitFor(title)
        compose.onNode(title).performClick()
        val item = hasText("Sarabande - Hoorn 3") and hasClickAction()
        waitFor(item)

        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_SPACE)
        compose.waitUntil(5_000) { compose.onAllNodes(item).fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        assertEquals("the same part", fileKey("bolero"), reader()?.scoreKey)
    }

    @Test
    fun fromASetlistTheTitleGoesToAnotherPieceOfIt() {
        val setlist = runBlocking {
            val ensemble = ensemble()
            db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1)).also {
                db.setlists().setPieces(it, listOf("bolero", "farandole").map { id -> PieceKey(ensemble, id) })
            }
        }
        show()
        compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Play").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Play").performClick()
        compose.waitUntil(10_000) { reader()?.position == 0 && reader()?.setlistId == setlist }

        goTo("Pavane", "Sarabande - Hoorn 3")

        compose.waitUntil(10_000) { reader()?.scoreKey == fileKey("farandole") }
        assertEquals("the second piece of the setlist", 1, reader()?.position)
        assertEquals("still in the setlist", setlist, reader()?.setlistId)
        assertTrue(
            "Back goes to the setlist",
            nav.previousBackStackEntry?.destination?.route?.contains("SetlistPieces") == true,
        )
    }

    private companion object {
        const val ENSEMBLE = "Reader pieces test"
    }
}
