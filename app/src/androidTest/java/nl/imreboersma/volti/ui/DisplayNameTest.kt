package nl.imreboersma.volti.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.EnsembleFiles
import nl.imreboersma.volti.SetlistPieces
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.NameParts
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.setlist.PieceKey
import nl.imreboersma.volti.setlist.Setlist
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** My own name for a file, given in its ensemble. It shows there and in its setlists, and I can remove it again. */
@RunWith(AndroidJUnit4::class)
class DisplayNameTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val db = VoltiDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private lateinit var nav: NavHostController

    @After
    fun clean() = runBlocking {
        db.ensembles().all().first().filter { it.name == "Name test" }.forEach { ensemble ->
            // Setlists outlive their ensemble now. The setlists of this test go with it.
            db.setlists().forEnsemble(ensemble.id).first().forEach { db.setlists().remove(it.id) }
            // So do the names that I gave its parts. They do not stay for the next run.
            db.files().all(ensemble.id).forEach { db.files().forgetName(it.scoreKey) }
            db.ensembles().remove(ensemble)
        }
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(text: String) = compose.waitUntil(10_000) { shows(text) }

    /** The field of the dialogue with [label] (Title, Composer, Arranger, Instrument), and what it holds. */
    private fun nameField(label: String, holding: String = "") =
        compose.onNode(hasSetTextAction() and hasText(label) and hasText(holding, substring = true))

    /** The confirm button of the dialogue. Its title says Rename too, but I can click only the button. */
    private fun renameButton() = compose.onNode(hasText("Rename") and hasClickAction())

    @Test
    fun aNameIGiveShowsInTheEnsembleAndTheSetlistAndCanGoBack() {
        val fileId = "f" + UUID.randomUUID()
        val (ensemble, setlist) = runBlocking {
            val ensemble = db.ensembles().add(
                Ensemble(
                    name = "Name test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            db.files().save(
                listOf(
                    EnsembleFile(ensemble, fileId, null, "Farandole-Hoorn_in_F.pdf", emptyList(), "0".repeat(32), 1),
                ),
            )
            ensemble to db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1)).also {
                db.setlists().setPieces(it, listOf(fileId).map { PieceKey(ensemble, it) })
            }
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        waitFor("Farandole-Hoorn_in_F")

        compose.onNodeWithContentDescription("More for Farandole-Hoorn_in_F").performClick()
        compose.onNodeWithText("Rename").performClick()
        // Starts from the cleaned file name, in its pieces.
        compose.waitUntil(10_000) { runCatching { nameField("Title", "Farandole").assertExists() }.isSuccess }
        nameField("Instrument", "Hoorn in F").assertExists()
        // Without a title there is no name to save. "Use the file name" is the way back to the file name.
        nameField("Title").performTextReplacement("")
        renameButton().assertIsNotEnabled()
        nameField("Title").performTextReplacement("Farandole")
        nameField("Composer").performTextReplacement("Bizet")
        nameField("Arranger").performTextReplacement("Smith")
        nameField("Instrument").performTextReplacement("F Horn 1")
        renameButton().performClick()
        waitFor("Bizet - Farandole - F Horn 1")
        // #126: the title large, and under it the composer, the arranger and the instrument.
        waitFor("Bizet · arr. Smith · F Horn 1")
        val title = compose.onNode(hasText("Bizet - Farandole - F Horn 1"), useUnmergedTree = true)
            .fetchSemanticsNode().layout().layoutInput.text.text
        // The cloud in front of a part that is not here is in the layout too.
        assertTrue("the title is the large text: $title", title.endsWith("Farandole") && "Bizet" !in title)
        assertEquals(
            "my name for the part, stored",
            "Bizet - Farandole - F Horn 1",
            runBlocking { db.files().all(ensemble).single().displayName },
        )
        assertEquals(
            "its pieces, stored",
            NameParts("Farandole", "Bizet", "Smith", "F Horn 1"),
            runBlocking { db.files().all(ensemble).single().parts },
        )

        compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
        waitFor("Bizet - Farandole - F Horn 1") // The setlist shows it by my name too.

        compose.onNodeWithContentDescription("More for Bizet - Farandole - F Horn 1").performClick()
        compose.onNodeWithText("Rename").performClick()
        compose.onNodeWithText("Use the file name").performClick()
        waitFor("Farandole-Hoorn_in_F")
        assertEquals("back to the file name", null, runBlocking { db.files().all(ensemble).single().displayName })
    }

    /** A tap beside Rename closes it, but not after I typed. Then only Cancel or Back does. */
    @Test
    fun aTapOutsideKeepsWhatITypedInRename() {
        val ensemble = runBlocking {
            val id = db.ensembles().add(
                Ensemble(name = "Name test", instrument = "Horn", folderId = "f" + UUID.randomUUID()),
            )
            db.files().save(
                listOf(EnsembleFile(id, "f" + UUID.randomUUID(), null, "Gigue.pdf", emptyList(), "0".repeat(32), 1)),
            )
            id
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        waitFor("Gigue")
        fun rename() {
            compose.onNodeWithContentDescription("More for Gigue").performClick()
            compose.onNodeWithText("Rename").performClick()
            compose.waitUntil(10_000) { runCatching { nameField("Title", "Gigue").assertExists() }.isSuccess }
        }
        rename()
        tapBesideTheDialogue()
        compose.waitUntil(5_000) { !shows("Cancel") }

        rename()
        nameField("Composer").performTextReplacement("Bach")
        compose.waitForIdle() // The dialogue knows that I typed.
        tapBesideTheDialogue()
        compose.waitForIdle()
        nameField("Composer", "Bach").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntil(5_000) { !shows("Cancel") }
    }

    /** When I save the suggested name as it is, it is the name I chose. The list shows it, not the file name. */
    @Test
    fun theSuggestedNameSavedAsItIsIsKept() {
        val fileId = "f" + UUID.randomUUID()
        val ensemble = runBlocking {
            val id = db.ensembles().add(
                Ensemble(
                    name = "Name test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            db.files().save(
                listOf(EnsembleFile(id, fileId, null, "Farandole-Hoorn_in_F.pdf", emptyList(), "0".repeat(32), 1)),
            )
            id
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        waitFor("Farandole-Hoorn_in_F")
        compose.onNodeWithContentDescription("More for Farandole-Hoorn_in_F").performClick()
        compose.onNodeWithText("Rename").performClick()
        compose.waitUntil(10_000) { runCatching { nameField("Title", "Farandole").assertExists() }.isSuccess }
        renameButton().performClick()
        compose.waitUntil(
            10_000,
        ) { !shows("Farandole-Hoorn_in_F") || runBlocking { db.files().all(ensemble).single().displayName } != null }
        assertEquals(
            "the cleaned name, stored",
            "Farandole - Hoorn in F",
            runBlocking { db.files().all(ensemble).single().displayName },
        )
    }
}

/** What [this] Text draws, from its layout. */
private fun SemanticsNode.layout(): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    return layouts.single()
}
