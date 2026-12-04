package nl.imreboersma.volti.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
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
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A part that is not on the device yet shows a cloud, which TalkBack says as words. A part that is here shows none. */
@RunWith(AndroidJUnit4::class)
class DownloadedLookTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val db = VoltiDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private lateinit var nav: NavHostController

    @After
    fun clean() = runBlocking<Unit> {
        db.ensembles().all().first().filter { it.name == "Cloud test" }.forEach { db.ensembles().remove(it) }
    }

    @Test
    fun onlyAPartNotHereHasTheCloud() {
        val ensemble = runBlocking {
            val id = db.ensembles().add(Ensemble(name = "Cloud test", instrument = "Hoorn 1", folderId = "fcloud"))
            db.files().save(
                listOf(
                    EnsembleFile(
                        id,
                        "here",
                        null,
                        "Bolero - Hoorn 1.pdf",
                        emptyList(),
                        "0".repeat(32),
                        1,
                        localMd5 = "1".repeat(32),
                    ),
                    EnsembleFile(id, "there", null, "Farandole - Hoorn 1.pdf", emptyList(), "0".repeat(32), 1),
                ),
            )
            id
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        compose.waitUntil(
            10_000,
        ) { compose.onAllNodesWithText("Farandole - Hoorn 1").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(
            "one part not on this tablet",
            1,
            compose.onAllNodes(hasContentDescription("Not on this", substring = true)).fetchSemanticsNodes().size,
        )
    }
}
