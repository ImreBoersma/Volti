package nl.imreboersma.volti.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.EnsembleFiles
import nl.imreboersma.volti.Settings
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.data.ForgottenWords
import nl.imreboersma.volti.data.instrumentGroup
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Parts I marked teach Volti a word for my part. It suggests by it, Settings shows it, and Forget undoes it. */
@RunWith(AndroidJUnit4::class)
class LearnedPartsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = VoltiDatabase.get(context)
    private lateinit var nav: NavHostController

    /** An instrument no other test plays, so only this test's decisions teach it. */
    private val instrument = "Zq" + UUID.randomUUID().toString().filter(Char::isLetter).take(6) + " 1"

    @After
    fun clean() = runBlocking<Unit> {
        db.ensembles().all().first().filter { it.name == "Learn test" }.forEach { db.ensembles().remove(it) }
        ForgottenWords(context).remember(instrumentGroup(instrument), "waldhoorn") // Only this test's word.
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun exists(description: String) = compose.onAllNodes(
        hasContentDescription(description),
    ).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aWordLearnedFromMyPartsIsSuggestedShownAndForgotten() {
        val ensemble = runBlocking {
            val id = db.ensembles().add(Ensemble(name = "Learn test", instrument = instrument, folderId = null))
            fun file(name: String, mine: Boolean = false, decided: Boolean = false) = EnsembleFile(
                id, "f" + UUID.randomUUID(), null, name, emptyList(),
                "0".repeat(
                    32,
                ),
                1, mine = mine, decided = decided, imported = true,
            )
            db.files().save(
                listOf(
                    file("Bolero - Waldhoorn 1.pdf", mine = true, decided = true),
                    file("Farandole - Waldhoorn 1.pdf", mine = true, decided = true),
                    file("Bolero - Waldhoorn 2.pdf", decided = true),
                    file("Farandole - Waldhoorn 2.pdf", decided = true),
                    file("Hymne - Waldhoorn 1.pdf"), // Not decided: now suggested.
                ),
            )
            id
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        compose.waitUntil(10_000) { shows("1 part looks like yours ($instrument).") }

        compose.runOnUiThread { nav.navigate(Settings) }
        compose.openSettingsSection("Learning")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("waldhoorn"))
        compose.waitUntil(10_000) { shows("waldhoorn") }
        compose.onNodeWithContentDescription("Forget waldhoorn").performClick()
        compose.waitUntil(10_000) { exists("Bring back waldhoorn") } // Listed as forgotten, so a tap loses nothing.

        compose.runOnUiThread { nav.popBackStack() } // Back in the ensemble: no longer suggested.
        compose.waitUntil(10_000) { !shows("1 part looks like yours ($instrument).") }

        compose.runOnUiThread { nav.navigate(Settings) }
        compose.openSettingsSection("Learning")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Bring back waldhoorn"))
        compose.onNodeWithContentDescription("Bring back waldhoorn").performClick()
        compose.waitUntil(10_000) { exists("Forget waldhoorn") }
    }
}
