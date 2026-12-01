package nl.imreboersma.volti.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Inside a folder, the first row goes one folder up: to the folder above, then the ensemble's top. */
@RunWith(AndroidJUnit4::class)
class FolderUpTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val db = VoltiDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private lateinit var nav: NavHostController

    @After
    fun clean() = runBlocking<Unit> {
        db.ensembles().all().first().filter { it.name == "Folder test" }.forEach { db.ensembles().remove(it) }
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun tap(text: String) {
        compose.waitUntil(10_000) { shows(text) }
        compose.onNodeWithText(text).performClick()
    }

    @Test
    fun theFirstRowGoesUpAFolder() {
        val ensemble = runBlocking {
            val id = db.ensembles().add(Ensemble(name = "Folder test", instrument = "Horn"))
            db.files().save(
                listOf(
                    EnsembleFile(
                        id,
                        "f1",
                        null,
                        "Mas que Nada.pdf",
                        listOf("Pop", "Latin"),
                        "0".repeat(32),
                        1,
                        imported = true,
                    ),
                ),
            )
            id
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        tap("Pop/")
        tap("Latin/")
        tap("Up to Pop")
        tap("Up to Folder test")
        compose.waitUntil(10_000) { shows("Pop/") }
        assertFalse("at the top, no way up", shows("Up to Folder test"))
    }
}
