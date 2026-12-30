package nl.imreboersma.volti.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Back never discards work. A new name that I typed and did not save is saved when I leave Settings. */
@RunWith(AndroidJUnit4::class)
class SettingsDraftTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val db = VoltiDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)

    @After
    fun clean() = runBlocking {
        db.ensembles().all().first().filter { it.name.startsWith("Draft test") }.forEach { db.ensembles().remove(it) }
    }

    @Test
    fun aNameTypedIsSavedAsILeave() {
        val id = runBlocking { db.ensembles().add(Ensemble(name = "Draft test", instrument = "Horn", folderId = null)) }
        var shown by mutableStateOf(true)
        compose.setContent { VoltiTheme { if (shown) SettingsScreen(onBack = {}) } }
        compose.openSettingsSection("Ensembles")
        val field = hasSetTextAction() and hasText("Draft test")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(field)
        compose.onNode(field).performTextReplacement("Draft test renamed")
        shown = false // Back to the library.
        compose.waitUntil(5_000) {
            runBlocking { db.ensembles().all().first().single { it.id == id }.name } == "Draft test renamed"
        }
    }

    /** A restore renamed it while Settings showed, and I typed nothing. When I leave, the restored name stays. */
    @Test
    fun aNameChangedElsewhereIsntPutBack() {
        val id = runBlocking { db.ensembles().add(Ensemble(name = "Draft test", instrument = "Horn", folderId = null)) }
        var shown by mutableStateOf(true)
        compose.setContent { VoltiTheme { if (shown) SettingsScreen(onBack = {}) } }
        compose.openSettingsSection("Ensembles")
        val field = hasSetTextAction() and hasText("Draft test")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(field)
        runBlocking { db.ensembles().rename(id, "Draft test restored", "Horn") }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasSetTextAction() and hasText("Draft test restored")).fetchSemanticsNodes().isNotEmpty()
        }
        shown = false
        compose.waitForIdle()
        Thread.sleep(500) // Room for a write of the old name, if one were made.
        assertEquals(
            "the restored name stays",
            "Draft test restored",
            runBlocking { db.ensembles().all().first().single { it.id == id }.name },
        )
    }

    /** There is no Save button: what I typed is saved as I go to the next field, and an emptied name comes back. */
    @Test
    fun aFieldSavesAsILeaveIt() {
        val id = runBlocking { db.ensembles().add(Ensemble(name = "Draft test", instrument = "Horn", folderId = null)) }
        compose.setContent { VoltiTheme { SettingsScreen(onBack = {}) } }
        compose.openSettingsSection("Ensembles")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasSetTextAction() and hasText("Draft test"))
        compose.onNodeWithText("Save").assertDoesNotExist()
        fun saved() = runBlocking { db.ensembles().all().first().single { it.id == id } }

        compose.onNode(hasSetTextAction() and hasText("Draft test")).performTextReplacement("Draft test renamed")
        compose.onNode(hasSetTextAction() and hasText("Horn")).performClick()
        compose.waitUntil(5_000) { saved().name == "Draft test renamed" }

        compose.onNode(hasSetTextAction() and hasText("Horn")).performTextReplacement("")
        compose.onNode(hasSetTextAction() and hasText("Draft test renamed")).performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasSetTextAction() and hasText("Horn")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("the empty field saved nothing", "Horn", saved().instrument)
    }

    /** The field keeps the focus when I go to another app, where Android can end Volti. */
    @Test
    fun aNameTypedIsSavedAsVoltiGoesToTheBackground() {
        val id = runBlocking { db.ensembles().add(Ensemble(name = "Draft test", instrument = "Horn", folderId = null)) }
        compose.setContent { VoltiTheme { SettingsScreen(onBack = {}) } }
        compose.openSettingsSection("Ensembles")
        val field = hasSetTextAction() and hasText("Draft test")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(field)
        compose.onNode(field).performTextReplacement("Draft test stopped")
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.waitUntil(5_000) {
            runBlocking { db.ensembles().all().first().single { it.id == id }.name } == "Draft test stopped"
        }
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    /** One colour of several: TalkBack says it as a choice of one, not a checkbox. */
    @Test
    fun anEnsemblesColorIsAChoiceOfOne() {
        runBlocking { db.ensembles().add(Ensemble(name = "Draft test", instrument = "Horn", folderId = null)) }
        compose.setContent { VoltiTheme { SettingsScreen(onBack = {}) } }
        compose.openSettingsSection("Ensembles")
        val blue = hasText("Blue") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(blue)
        compose.onAllNodes(
            blue,
        ).onFirst().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
    }
}
