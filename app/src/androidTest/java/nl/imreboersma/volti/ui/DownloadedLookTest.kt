package nl.imreboersma.volti.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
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
import org.junit.Assert.assertTrue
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
                    // The same name, not here: the cloud is the only difference.
                    EnsembleFile(id, "there too", null, "Bolero - Hoorn 1.pdf", emptyList(), "0".repeat(32), 1),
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
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Bolero - Hoorn 1").fetchSemanticsNodes().size == 2 }
        val notHere = hasContentDescription("Not on this", substring = true)
        assertEquals(
            "two parts not on this tablet",
            2,
            compose.onAllNodes(notHere, useUnmergedTree = true).fetchSemanticsNodes().size,
        )
        // #125: the name of a part that is here starts where its row starts. One that is not here has the cloud in
        // front of its name, in the same line: the same name is wider by the cloud.
        val bolero = hasText("Bolero - Hoorn 1")
        val row = compose.onNode(bolero and !notHere).getBoundsInRoot() // The row, with its texts merged.
        val here = compose.onNode(bolero and !notHere, useUnmergedTree = true).getBoundsInRoot()
        val there = compose.onNode(bolero and notHere, useUnmergedTree = true).getBoundsInRoot()
        assertEquals("the name at the left", row.left.value, here.left.value, 1f)
        assertEquals("the cloud at the left", here.left.value, there.left.value, 1f)
        assertTrue(
            "the cloud in front of the name",
            (there.right - there.left - (here.right - here.left)).value > CLOUD_DP,
        )
    }
}

/** Most of 1 em of the name's 16 sp: the cloud and its space are wider than this. */
private const val CLOUD_DP = 12f
