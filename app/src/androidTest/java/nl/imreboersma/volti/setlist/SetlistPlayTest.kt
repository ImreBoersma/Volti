package nl.imreboersma.volti.setlist

import android.app.Application
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.SetlistPieces
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.data.setLinesView
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID

/** A setlist played like one book: past a piece's last page into the next, back into the previous one's last page. */
@RunWith(AndroidJUnit4::class)
class SetlistPlayTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = VoltiDatabase.get(context)
    private lateinit var nav: NavHostController

    /** A PDF of [pages] pages, stored on the device as an ensemble file is: by its md5. */
    private fun piece(ensembleId: Long, id: String, pages: Int): EnsembleFile {
        val doc = PdfDocument()
        repeat(pages) { i ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            page.canvas.drawRect(100f, 100f, 150f + 40f * i, 300f, Paint().apply { color = Color.BLACK })
            doc.finishPage(page)
        }
        val bytes = ByteArrayOutputStream().also { doc.writeTo(it) }.toByteArray()
        doc.close()
        val md5 = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
        Syncer.get(context).fileFor(md5).apply { parentFile?.mkdirs() }.writeBytes(bytes)
        return EnsembleFile(
            ensembleId, id, null, "$id.pdf", emptyList(), md5, bytes.size.toLong(),
            localMd5 = md5,
            mine = true,
        )
    }

    /** The reading settings as they were: some tests switch half-page turns off, and these are my own on a tablet. */
    private val before = runBlocking { nl.imreboersma.volti.data.ReaderSettingsStore(context).settings.first() }

    @After
    fun clean() = runBlocking {
        nl.imreboersma.volti.data.ReaderSettingsStore(context).setHalfPageTurns(before.halfPageTurns)
        nl.imreboersma.volti.data.ReaderSettingsStore(context).setTwoPages(before.twoPages)
        db.ensembles().all().first().filter { it.name == "Setlist play test" }.forEach { ensemble ->
            // Setlists outlive their ensemble now: this test's go with it.
            db.setlists().forEnsemble(ensemble.id).first().forEach { db.setlists().remove(it.id) }
            // So do the names I gave its parts: not left behind for the next run.
            db.files().all(ensemble.id).forEach {
                db.files().forgetName(it.scoreKey)
                nl.imreboersma.volti.data.ReaderSettingsStore(context).setLinesView(it.scoreKey, false)
            }
            Syncer.get(context).remove(ensemble) // With the PDFs written for it.
        }
    }

    private fun showing(description: String) = compose.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, description),
    ).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(description: String) = compose.waitUntil(10_000) { showing(description) }

    private fun reader() = nav.currentBackStackEntry?.takeIf {
        it.destination.route?.contains(
            "Reader",
        ) == true
    }?.toRoute<Reader>()

    private fun turn(forward: Boolean) = compose.onRoot().performTouchInput {
        click(
            Offset(width * if (forward) 0.75f else 0.25f, height * 0.5f),
        )
    }

    @Test
    fun aSetlistPlaysOnFromPieceToPiece() {
        val setlist = runBlocking {
            val ensemble = db.ensembles().add(
                Ensemble(
                    name = "Setlist play test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            db.files().save(listOf(piece(ensemble, "first", pages = 2), piece(ensemble, "second", pages = 3)))
            db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1)).also {
                db.setlists().setPieces(it, listOf("first", "second").map { PieceKey(ensemble, it) })
            }.also { db.files().rename("second", "Bizet - Farandole") } // The reader's line says my name.
        }
        // Whole-page turns, whatever is set on the device.
        runBlocking { nl.imreboersma.volti.data.ReaderSettingsStore(context).setHalfPageTurns(false) }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Play").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Play").performClick()

        waitFor("Page 1 of 2")
        assertEquals("the first piece playing", 0, reader()?.position)
        turn(forward = true)
        waitFor("Page 2 of 2")
        turn(forward = true) // Past the first piece's last page: the second piece, from its start.
        waitFor("Page 1 of 3")
        assertEquals("past its last page: the second piece", 1, reader()?.position)
        compose.waitUntil(10_000) { saying("2 / 2 · Bizet - Farandole") }
        turn(forward = false) // Back before its first page: the first piece, at its last page.
        waitFor("Page 2 of 2")
        assertEquals("back before its first page: the first piece again", 0, reader()?.position)

        compose.runOnUiThread { nav.popBackStack() } // Back goes to the setlist, not through the pieces played.
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Play").fetchSemanticsNodes().isNotEmpty() }
    }

    /** #146: the view of the lines plays a setlist too. Its pedal goes past the last line into the next piece. */
    @Test
    fun inTheViewOfTheLinesThePedalPlaysOnIntoTheNextPiece() {
        val setlist = runBlocking {
            val ensemble = db.ensembles().add(
                Ensemble(
                    name = "Setlist play test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            db.files().save(listOf(piece(ensemble, "first", pages = 2), piece(ensemble, "second", pages = 3)))
            db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1)).also {
                db.setlists().setPieces(it, listOf("first", "second").map { PieceKey(ensemble, it) })
            }
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Play").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Play").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription("Show the lines large").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Show the lines large").performClick()

        // A page without staves is one line.
        fun showsLineOf(page: Int) = compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription("Line 1 of page $page").fetchSemanticsNodes().isNotEmpty()
        }
        showsLineOf(1)
        pedal(KeyEvent.KEYCODE_PAGE_DOWN)
        showsLineOf(2)
        pedal(KeyEvent.KEYCODE_PAGE_DOWN)
        waitFor("Page 1 of 3") // The second piece, in its own view: whole pages.
        assertEquals(1, reader()?.position)
        pedal(KeyEvent.KEYCODE_PAGE_UP)
        showsLineOf(2) // The first piece again, at its end.
        assertEquals(0, reader()?.position)
    }

    private fun pedal(key: Int) = InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)

    /**
     * The check of #97: with two pages, a piece that ends on a left page has an empty right page. The next piece starts
     * on a new pair, and back from it goes to the last pair of the piece before.
     */
    @Test
    fun withTwoPagesEachPieceStartsOnANewPair() {
        val setlist = runBlocking {
            val ensemble = db.ensembles().add(
                Ensemble(
                    name = "Setlist play test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            db.files().save(listOf(piece(ensemble, "first", pages = 3), piece(ensemble, "second", pages = 2)))
            db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1)).also {
                db.setlists().setPieces(it, listOf("first", "second").map { PieceKey(ensemble, it) })
            }
        }
        runBlocking {
            nl.imreboersma.volti.data.ReaderSettingsStore(context).setHalfPageTurns(false)
            nl.imreboersma.volti.data.ReaderSettingsStore(context).setTwoPages(true)
        }
        compose.setContent {
            nav = rememberNavController()
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(1280.dp, 800.dp))) {
                VoltiTheme { VoltiApp(nav) } // A tablet on its side.
            }
        }
        compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Play").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Play").performClick()

        waitFor("Pages 1 and 2 of 3")
        turnOnTheReader(forward = true)
        waitFor("Page 3 of 3") // On the left, with nothing beside it.
        turnOnTheReader(forward = true)
        waitFor("Pages 1 and 2 of 2")
        assertEquals("the second piece, on a new pair", 1, reader()?.position)
        turnOnTheReader(forward = false)
        waitFor("Page 3 of 3")
        assertEquals("back: the last pair of the first piece", 0, reader()?.position)
    }

    /** A tap on the reader itself: a forced window size on a smaller screen makes the reader smaller than the root. */
    private fun turnOnTheReader(forward: Boolean) =
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)).performTouchInput {
            click(Offset(width * if (forward) 0.75f else 0.25f, height * 0.5f))
        }

    /** Volti still looks for the next piece, and I turn back to stay. This piece stays. The previous one stays shut. */
    @Test
    fun turningBackWhileTheNextPieceIsFoundStaysInThisPiece() = runBlocking {
        val ensemble = db.ensembles().add(
            Ensemble(
                name = "Setlist play test",
                instrument = "Horn",
                folderId = "f" + UUID.randomUUID().toString().take(12),
            ),
        )
        val names = listOf("first", "second", "third")
        db.files().save(names.map { piece(ensemble, it, pages = 1) })
        val setlist = db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1)).also {
            db.setlists().setPieces(it, names.map { name -> PieceKey(ensemble, name) })
        }
        val app = context.applicationContext as Application
        val here = mapOf("uri" to "file:///second.pdf", "setlistId" to setlist, "position" to 1)
        val player = SetlistPlayerViewModel(app, SavedStateHandle(here))
        val opened = mutableListOf<Int>()
        val held = CompletableDeferred<Unit>()
        withContext(Dispatchers.Main) {
            player.go(+1) {
                opened += it.position
                held.await() // The next piece, still opening.
            }
        }
        withTimeout(10_000) { while (opened.isEmpty()) delay(10) }
        withContext(Dispatchers.Main) { player.go(-1) { opened += it.position } }
        delay(1_000)
        assertEquals("only the next piece was on its way", listOf(2), opened)
        assertFalse("nothing being opened is said", player.line.value is Line.Opening)
    }

    private fun saying(text: String) = compose.onAllNodesWithText(
        text,
        substring = true,
    ).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun piecesThatAreGoneOrNotMineAreSkippedSayingWhyAndTheEndIsSaid() {
        val setlist = runBlocking {
            val ensemble = db.ensembles().add(
                Ensemble(
                    name = "Setlist play test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            db.files().save(listOf(piece(ensemble, "only", pages = 2)))
            db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1)).also {
                // "gone" left the ensemble. "Harbour Lights" came in a shared setlist, and I have no part for it (#138).
                db.setlists().setPieces(it, listOf("gone", "only").map { PieceKey(ensemble, it) })
                db.setlists().addEntries(listOf(SetlistEntry(it, 0, "title:a", -1, SharedPiece("Harbour Lights"))))
            }
        }
        runBlocking { nl.imreboersma.volti.data.ReaderSettingsStore(context).setHalfPageTurns(false) }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Play").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Play").performClick()

        waitFor("Page 1 of 2")
        assertEquals("the two pieces skipped: the third playing", 2, reader()?.position)
        compose.waitUntil(10_000) { saying("Harbour Lights skipped. You have no part for it.") }
        compose.waitUntil(10_000) { saying("A piece skipped. It isn't in Google Drive any more.") }
        turn(forward = true)
        waitFor("Page 2 of 2")
        compose.waitUntil(10_000) { !saying("skipped") } // Said until I turned a page.
        turn(forward = true)
        compose.waitUntil(10_000) { saying("End of the setlist") }
        turn(forward = false)
        waitFor("Page 1 of 2")
        compose.waitUntil(10_000) { !saying("End of the setlist") }
    }
}
