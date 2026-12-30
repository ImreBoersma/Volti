package nl.imreboersma.volti.setlist

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.EnsembleFiles
import nl.imreboersma.volti.SetlistPieces
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.tapBesideTheDialogue
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The setlists of an ensemble in its own screen: the newest three first, and gone during a search. */
@RunWith(AndroidJUnit4::class)
class SetlistsInEnsembleTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val db = VoltiDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private lateinit var nav: NavHostController

    @After
    fun clean() = runBlocking {
        db.ensembles().all().first().filter { it.name == "Setlists in ensemble" }.forEach { ensemble ->
            // Setlists outlive their ensemble now. Thus this test deletes its setlists with the ensemble.
            db.setlists().forEnsemble(ensemble.id).first().forEach { db.setlists().remove(it.id) }
            db.ensembles().remove(ensemble)
        }
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theNewestThreeShowAboveTheScoresTheRestUnfoldAndSearchHidesThem() {
        val ensemble = runBlocking {
            val id = db.ensembles().add(Ensemble(name = "Setlists in ensemble", instrument = "Horn"))
            db.files().save(
                listOf(EnsembleFile(id, "f1", null, "Overture.pdf", emptyList(), "0".repeat(32), 1, imported = true)),
            )
            (1..5).forEach {
                db.setlists().add(
                    Setlist(ensembleId = id, name = "Concert $it", createdAt = it.toLong()),
                )
            }
            id
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        compose.waitUntil(10_000) { shows("Concert 5") }
        listOf("Concert 5", "Concert 4", "Concert 3", "Overture").forEach { assertTrue("$it shows", shows(it)) }
        assertTrue("only the newest three", !shows("Concert 2"))

        compose.onNodeWithText("All 5 setlists").performClick()
        compose.waitUntil(5_000) { shows("Concert 1") }

        compose.onNode(hasSetTextAction() and hasText("Search this ensemble")).performTextInput("overture")
        compose.waitUntil(5_000) { !shows("Concert 5") } // A search shows only what it found.
        assertTrue("the setlist it found", shows("Overture"))
    }

    @Test
    fun aNewSetlistStartsFromTheEnsemble() {
        val ensemble = runBlocking { db.ensembles().add(Ensemble(name = "Setlists in ensemble", instrument = "Horn")) }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        compose.waitUntil(10_000) { shows("New setlist") }
        compose.onNodeWithText("New setlist").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Kerstconcert")
        compose.onNodeWithText("Make setlist").performClick()
        compose.waitUntil(10_000) { nav.currentBackStackEntry?.destination?.route?.contains("SetlistPieces") == true }
        val opened = runBlocking { db.setlists().forEnsemble(ensemble).first().single() }
        assertEquals("the setlist I made, with the name I typed", "Kerstconcert", opened.name)
        assertEquals(
            "the new setlist opened",
            opened.id,
            nav.currentBackStackEntry!!.toRoute<SetlistPieces>().setlistId,
        )
    }

    /** A tap beside the dialogue closes it, but not after I typed. Then only Cancel or Back does. */
    @Test
    fun aTapOutsideKeepsTheNameITyped() {
        val ensemble = runBlocking { db.ensembles().add(Ensemble(name = "Setlists in ensemble", instrument = "Horn")) }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        compose.waitUntil(10_000) { shows("New setlist") }
        compose.onNodeWithText("New setlist").performClick()
        compose.waitUntil(5_000) { shows("Make setlist") }
        tapBesideTheDialogue()
        compose.waitUntil(5_000) { !shows("Make setlist") }

        compose.onNodeWithText("New setlist").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Kerstconcert")
        compose.waitForIdle() // The dialogue knows that I typed.
        tapBesideTheDialogue()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction() and hasText("Kerstconcert")).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntil(5_000) { !shows("Make setlist") }
    }

    @Test
    fun manySetlistsUnfoldedLeaveTheSearchAndTheScoresWithinReach() {
        val ensemble = runBlocking {
            val id = db.ensembles().add(Ensemble(name = "Setlists in ensemble", instrument = "Horn"))
            db.files().save(
                listOf(EnsembleFile(id, "f1", null, "Overture.pdf", emptyList(), "0".repeat(32), 1, imported = true)),
            )
            (1..20).forEach {
                db.setlists().add(
                    Setlist(ensembleId = id, name = "Concert $it", createdAt = it.toLong()),
                )
            }
            id
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        compose.waitUntil(10_000) { shows("All 20 setlists") }
        compose.onNodeWithText("All 20 setlists").performClick()
        compose.waitUntil(5_000) { shows("Concert 1") }
        // The search field stays on screen, and the score is in the list below the setlists (or beside them).
        compose.onNode(hasSetTextAction() and hasText("Search this ensemble")).assertIsDisplayed()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Overture"))
        compose.onNodeWithText("Overture").assertIsDisplayed()
    }

    /** With many parts, the ensemble still opens at its top. The setlists are in view, not scrolled past. */
    @Test
    fun anEnsembleWithManyPartsOpensAtTheSetlists() {
        val ensemble = runBlocking {
            val id = db.ensembles().add(Ensemble(name = "Setlists in ensemble", instrument = "Horn"))
            db.files().save(
                (1..30).map {
                    EnsembleFile(
                        id, "f$it", null, "Part $it.pdf", emptyList(),
                        "0".repeat(
                            32,
                        ),
                        1, imported = true, mine = it % 2 == 0, decided = true,
                    )
                },
            )
            db.setlists().add(Setlist(ensembleId = id, name = "Tonight", createdAt = 1))
            id
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        compose.waitUntil(10_000) { shows("Part 2") }
        compose.waitForIdle()
        Thread.sleep(1_000) // Time for content that loads later to push the setlists away, if it does.
        compose.onNodeWithText("Tonight").assertIsDisplayed()
    }
}
