package nl.imreboersma.volti.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.EnsembleFiles
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The pull down is a gesture. TalkBack offers Check Google Drive now on an area of the screen that it can land on. */
@RunWith(AndroidJUnit4::class)
class CheckDriveActionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val db = VoltiDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private lateinit var nav: NavHostController

    @After
    fun clean() = runBlocking {
        db.ensembles().all().first().filter { it.name == "Check test" }.forEach { db.ensembles().remove(it) }
    }

    private val hasCheckNow = SemanticsMatcher("offers Check Google Drive now") { node ->
        node.config.getOrNull(SemanticsActions.CustomActions).orEmpty().any { it.label == "Check Google Drive now" }
    }

    /** A node that TalkBack lands on says something, a text or a description. */
    private fun landsOnIt() = compose.onAllNodes(hasCheckNow, useUnmergedTree = true).fetchSemanticsNodes().any {
        it.config.getOrNull(SemanticsProperties.Text) != null ||
            it.config.getOrNull(SemanticsProperties.ContentDescription) != null
    }

    @Test
    fun theLibraryOffersItWhereTalkBackLands() {
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Library").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("on a node with a text", landsOnIt())
    }

    @Test
    fun anEnsembleOffersItWhereTalkBackLands() {
        val id = runBlocking {
            db.ensembles().add(Ensemble(name = "Check test", instrument = "Horn", folderId = "fCheckTest"))
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(id)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Check test").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("on a node with a text", landsOnIt())
    }
}
