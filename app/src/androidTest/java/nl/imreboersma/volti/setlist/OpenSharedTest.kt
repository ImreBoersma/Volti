package nl.imreboersma.volti.setlist

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.SetlistPieces
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** A shared setlist opens with my own parts, and one confirmation makes it mine (#137). */
@RunWith(AndroidJUnit4::class)
class OpenSharedTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = VoltiDatabase.get(context)
    private lateinit var nav: NavHostController

    @After
    fun clean() = runBlocking {
        db.ensembles().all().first().filter { it.name == ENSEMBLE }.forEach { db.ensembles().remove(it) }
        db.setlists().all().first().filter { it.name == SETLIST }.forEach { db.setlists().remove(it.id) }
    }

    /** As another app hands it over: a content:// URI to the file. */
    private fun shared(text: String): Uri {
        val file = File(File(context.cacheDir, "shared").apply { mkdirs() }, "${UUID.randomUUID()}.volti")
        file.writeText(text)
        return FileProvider.getUriForFile(context, "${context.packageName}.shared", file)
    }

    private fun open(uris: List<Uri>) {
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav, shared = flowOf(uris)) }
        }
    }

    private fun waitFor(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun aSharedSetlistOpensWithMyPartsAndBecomesMine() {
        val ensemble = runBlocking {
            val id = db.ensembles().add(
                Ensemble(name = ENSEMBLE, instrument = "Horn", folderId = "f" + UUID.randomUUID().toString().take(12)),
            )
            fun part(fileId: String, name: String, mine: Boolean = false) =
                EnsembleFile(id, fileId, null, "$name.pdf", emptyList(), "0".repeat(32), 1, mine = mine)
            db.files().save(
                listOf(
                    part("harbour", "Ana Ruiz - Harbour Lights - Horn 1", mine = true),
                    part("bellsHorn", "Marten Vos - Morning Bells - Horn 1"),
                    part("bellsTrumpet", "Marten Vos - Morning Bells - Trumpet 1"),
                ),
            )
            id
        }
        val setlist = SharedSetlist(
            SHARED_SETLIST_FORMAT,
            SETLIST,
            listOf(SharedPiece("harbour lights", "Ana Ruiz"), SharedPiece("Morning Bells"), SharedPiece("Night Bells")),
        )
        open(listOf(shared(encodeSharedSetlist(setlist))))

        waitFor("1. harbour lights")
        compose.onNodeWithText("Ana Ruiz - Harbour Lights - Horn 1").assertExists() // Mine, the only one.
        compose.onNodeWithText("Not in your parts").assertExists()
        compose.onNodeWithText("2. Morning Bells").performClick() // Two parts: I pick.
        compose.onNodeWithText("Marten Vos - Morning Bells - Horn 1").performClick()
        waitFor("Marten Vos - Morning Bells - Horn 1")
        compose.onNodeWithText("Make setlist").performClick()

        compose.waitUntil(10_000) { nav.currentBackStackEntry?.destination?.route?.contains("SetlistPieces") == true }
        val id = nav.currentBackStackEntry!!.toRoute<SetlistPieces>().setlistId
        val pieces = runBlocking { db.setlists().pieces(id).first() }
        assertEquals(
            "my parts in order, then the name",
            listOf("harbour", "bellsHorn"),
            pieces.take(2).map { it.fileId },
        )
        assertEquals("the piece I have no part for", SharedPiece("Night Bells"), pieces[2].name)
        assertEquals(
            "in the ensemble of its parts",
            ensemble,
            runBlocking { db.setlists().observe(id).first()?.ensembleId },
        )
    }

    @Test
    fun aNewerSetlistSaysSo() {
        open(listOf(shared("""{"kind": "volti-setlist", "format": 99}""")))
        waitFor("Can't open this setlist: it was made with a newer Volti. Update Volti and try again.")
    }

    /** One share with a PDF and a setlist: the setlist opens, and the PDF goes to the import, which asks where. */
    @Test
    fun aPdfAndASetlistInOneShareEachGoTheirWay() {
        val pdf = File(File(context.cacheDir, "shared").apply { mkdirs() }, "${UUID.randomUUID()}.pdf")
        pdf.writeText("%PDF-1.4\n% a part\n")
        val setlist = SharedSetlist(SHARED_SETLIST_FORMAT, SETLIST, listOf(SharedPiece("Morning Bells")))
        open(
            listOf(
                FileProvider.getUriForFile(context, "${context.packageName}.shared", pdf),
                shared(encodeSharedSetlist(setlist)),
            ),
        )

        compose.waitUntil(10_000) {
            val routes = nav.currentBackStack.value.mapNotNull { it.destination.route }
            routes.any { "OpenShared" in it } && routes.any { "ImportInto" in it }
        }
    }

    /** A piece played twice is in the setlist once as my part, and once as its name: a part is in a setlist once. */
    @Test
    fun aPiecePlayedTwiceIsAddedOnce() {
        runBlocking {
            val id = db.ensembles().add(
                Ensemble(name = ENSEMBLE, instrument = "Horn", folderId = "f" + UUID.randomUUID().toString().take(12)),
            )
            val anthem = EnsembleFile(id, "anthem", null, "Anthem - Horn 1.pdf", emptyList(), "0".repeat(32), 1)
            db.files().save(listOf(anthem.copy(mine = true)))
        }
        val setlist = SharedSetlist(
            SHARED_SETLIST_FORMAT,
            SETLIST,
            listOf(SharedPiece("Anthem"), SharedPiece("Anthem")),
        )
        open(listOf(shared(encodeSharedSetlist(setlist))))
        waitFor("2. Anthem")
        compose.onNodeWithText("Make setlist").performClick()

        compose.waitUntil(10_000) { nav.currentBackStackEntry?.destination?.route?.contains("SetlistPieces") == true }
        val pieces = runBlocking {
            db.setlists().pieces(nav.currentBackStackEntry!!.toRoute<SetlistPieces>().setlistId).first()
        }
        assertEquals("my part, then the name", listOf("anthem", null), pieces.map { it.file?.fileId })
        assertEquals("the second as its name", SharedPiece("Anthem"), pieces[1].name)
    }
}

private const val ENSEMBLE = "Open shared test"
private const val SETLIST = "Spring concert shared"
