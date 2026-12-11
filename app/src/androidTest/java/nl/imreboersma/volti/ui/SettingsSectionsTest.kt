package nl.imreboersma.volti.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opens [section] in Settings: a tap on its row. When the page takes the window, the section is open already. */
fun ComposeTestRule.openSettingsSection(section: String) {
    val row = hasText(section) and hasClickAction()
    if (onAllNodes(row).fetchSemanticsNodes().isNotEmpty()) onNode(row).performClick()
}

/** #116: Settings is a list of sections, and each section has a page. Both layouts, whatever the device is. */
@RunWith(AndroidJUnit4::class)
class SettingsSectionsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val db = VoltiDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)

    @After
    fun clean() = runBlocking {
        db.ensembles().all().first().filter {
            it.name.startsWith(
                "Sections test",
            )
        }.forEach { db.ensembles().remove(it) }
    }

    private fun showing(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    /** Settings in a window [width] wide. */
    private fun settingsIn(width: Dp) = compose.setContent {
        val real = LocalWindowInfo.current
        val px = with(LocalDensity.current) { width.roundToPx() }
        val window = object : WindowInfo by real {
            override val containerSize get() = IntSize(px, real.containerSize.height)
        }
        CompositionLocalProvider(LocalWindowInfo provides window) { VoltiTheme { SettingsScreen(onBack = {}) } }
    }

    @Test
    fun aNarrowWindowOpensAPageAndBackGoesToTheList() {
        settingsIn(600.dp)
        listOf("Reading", "Marks", "Appearance", "Ensembles", "Learning", "Backup").forEach {
            assertTrue("$it is in the list", showing(it))
        }
        compose.openSettingsSection("Learning")
        compose.waitUntil(5_000) { showing("What Rename learned") && !showing("Backup") }
        compose.onNodeWithContentDescription("Back to Settings").performClick()
        compose.waitUntil(5_000) { showing("Backup") && !showing("What Rename learned") }

        // The system's Back does the same, and stays in Settings.
        compose.openSettingsSection("Learning")
        compose.waitUntil(5_000) { showing("What Rename learned") }
        Espresso.pressBack()
        compose.waitUntil(5_000) { showing("Backup") && !showing("What Rename learned") }
    }

    @Test
    fun aWideWindowShowsTheListBesideThePage() {
        settingsIn(1000.dp)
        compose.waitUntil(5_000) { showing("Crop margins") } // Reading is open at first.
        compose.openSettingsSection("Learning")
        compose.waitUntil(5_000) { showing("What Rename learned") }
        assertTrue("the list beside the page", showing("Backup") && !showing("Crop margins"))
    }

    /** I typed a name and go back to the list: the name is saved, as when I leave Settings. */
    @Test
    fun aNameTypedIsSavedAsILeaveThePage() {
        val id = runBlocking {
            db.ensembles().add(
                Ensemble(name = "Sections test", instrument = "Horn", folderId = null),
            )
        }
        settingsIn(600.dp)
        compose.openSettingsSection("Ensembles")
        compose.onNode(hasSetTextAction() and hasText("Sections test")).performTextReplacement("Sections test renamed")
        // The button, not the system's Back: with the keyboard open, that Back closes the keyboard first.
        compose.onNodeWithContentDescription("Back to Settings").performClick()
        compose.waitUntil(5_000) {
            runBlocking { db.ensembles().all().first().single { it.id == id }.name } == "Sections test renamed"
        }
    }
}
