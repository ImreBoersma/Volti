package nl.imreboersma.volti.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.IntSize
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.EnsembleFiles
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * When I turn the tablet, landscape is an expanded window and portrait a compact one. An ensemble arranges its setlists
 * differently in each. What I did in a dialogue comes back as I left it.
 */
@RunWith(AndroidJUnit4::class)
class RotationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val db = VoltiDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private lateinit var nav: NavHostController
    private var landscape by mutableStateOf(true)

    /** Wide enough for the pane of the setlists, or not, as the tablet turns. */
    private val window = object : WindowInfo {
        override val isWindowFocused = true
        override val containerSize get() = if (landscape) IntSize(4000, 2400) else IntSize(1000, 2400)
    }

    @After
    fun clean() = runBlocking {
        db.ensembles().all().first().filter { it.name == "Rotation test" }.forEach { ensemble ->
            db.setlists().forEnsemble(ensemble.id).first().forEach { db.setlists().remove(it.id) }
            db.ensembles().remove(ensemble)
        }
    }

    private fun inDialog(text: String) = hasText(text) and hasAnyAncestor(isDialog())
    private val field = hasSetTextAction() and hasAnyAncestor(isDialog())

    private fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** An ensemble with two parts suggested as mine, open in its screen, in landscape or not. */
    private fun openEnsemble(landscape: Boolean = true): StateRestorationTester {
        this.landscape = landscape
        val ensemble = runBlocking {
            val id = db.ensembles().add(Ensemble(name = "Rotation test", instrument = "Horn 1"))
            db.files().save(
                listOf("Bolero - Horn 1.pdf", "Farandole - Horn 1.pdf").map {
                    EnsembleFile(id, it, null, it, emptyList(), "0".repeat(32), 1, imported = true)
                },
            )
            id
        }
        val tester = StateRestorationTester(compose)
        tester.setContent {
            nav = rememberNavController()
            CompositionLocalProvider(LocalWindowInfo provides window) { VoltiTheme { VoltiApp(nav) } }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        compose.waitUntil(10_000) { shows("Review") }
        return tester
    }

    /** Turned the other way and back to life, as after a rotation. */
    private fun StateRestorationTester.turn() {
        landscape = !landscape
        emulateSavedInstanceStateRestore()
    }

    @Test
    fun aSuggestionIUntickedStaysUnticked() {
        val tester = openEnsemble()
        compose.onNodeWithText("Review").performClick()
        compose.waitUntil(5_000) { shows("Bolero - Horn 1") }
        compose.onNode(inDialog("Bolero - Horn 1")).performClick()
        tester.turn()
        compose.waitUntil(10_000) { compose.onAllNodes(inDialog("Bolero - Horn 1")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(inDialog("Bolero - Horn 1")).assertIsOff()
        compose.onNode(inDialog("Farandole - Horn 1")).assertIsOn()
    }

    /** A tap beside the dialogue does not tick the part again that I unticked. */
    @Test
    fun aTapOutsideKeepsWhatIUnticked() {
        openEnsemble()
        compose.onNodeWithText("Review").performClick()
        compose.waitUntil(5_000) { shows("Bolero - Horn 1") }
        compose.onNode(inDialog("Bolero - Horn 1")).performClick()
        compose.waitForIdle()
        tapBesideTheDialogue()
        compose.waitForIdle()
        compose.onNode(inDialog("Bolero - Horn 1")).assertIsOff()
    }

    @Test
    fun aNameHalfTypedInPortraitStaysInLandscape() {
        val tester = openEnsemble(landscape = false)
        compose.onNodeWithContentDescription("More for Bolero - Horn 1").performClick()
        compose.onNodeWithText("Rename").performClick()
        val title = field and hasText("Title")
        compose.waitUntil(5_000) { compose.onAllNodes(title).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(title).performTextReplacement("Bolero, 2nd")
        tester.turn()
        compose.waitUntil(10_000) { compose.onAllNodes(title).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(title).assertTextContains("Bolero, 2nd")
    }

    @Test
    fun anOpenMenuStaysOpen() {
        val tester = openEnsemble(landscape = false) // In portrait. There is room for the ⋮ of the row on a phone too.
        compose.onNodeWithContentDescription("More for Bolero - Horn 1").performClick()
        compose.waitUntil(5_000) { shows("Rename") }
        tester.turn()
        compose.waitUntil(10_000) { shows("Bolero - Horn 1") }
        assertTrue("The menu closed as the tablet turned", shows("Rename"))
    }

    @Test
    fun aSetlistNameHalfTypedStays() {
        val tester = openEnsemble()
        compose.onNodeWithText("New setlist").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(field).performTextInput("Kerstconc")
        tester.turn()
        compose.waitUntil(10_000) { compose.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(field).assertTextContains("Kerstconc")
    }
}
