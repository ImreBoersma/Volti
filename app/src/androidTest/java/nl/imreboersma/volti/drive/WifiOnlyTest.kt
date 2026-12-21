package nl.imreboersma.volti.drive

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.SettingsScreen
import nl.imreboersma.volti.ui.openSettingsSection
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** #122: with downloads on Wi-Fi only, a part does not download on mobile data, and it says why. */
@RunWith(AndroidJUnit4::class)
class WifiOnlyTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = VoltiDatabase.get(context)
    private val syncer = Syncer.get(context)
    private val settings = ReaderSettingsStore(context)
    private val realMetered = syncer.metered
    private val realWhenFree = syncer.whenFree

    /** What Volti does when Wi-Fi comes. The test does not wait for a real network. */
    private var onWifi: (() -> Unit)? = null
    private var wasWifiOnly = false
    private var ensemble = 0L
    private val name = "Farandole zq" + UUID.randomUUID().toString().take(6) + " - Hoorn"
    private val fileId = "f" + UUID.randomUUID()

    @Before
    fun seed() = runBlocking {
        wasWifiOnly = settings.settings.first().wifiOnly
        settings.setWifiOnly(true)
        syncer.metered = { true } // Mobile data.
        syncer.whenFree = { onWifi = it }
        // A part in Drive that is not on the device. No folder, so the screens do not sync.
        ensemble = db.ensembles().add(Ensemble(name = "Wi-Fi test Harmonie", instrument = "Horn", folderId = null))
        db.files().save(listOf(EnsembleFile(ensemble, fileId, null, name, emptyList(), "0".repeat(32), 1, mine = true)))
    }

    @After
    fun clean() = runBlocking {
        syncer.metered = realMetered
        syncer.whenFree = realWhenFree
        settings.setWifiOnly(wasWifiOnly)
        db.ensembles().all().first().filter { it.name.startsWith("Wi-Fi test") }.forEach { db.ensembles().remove(it) }
    }

    @Test
    fun noDownloadStartsOnMobileData() = runBlocking {
        assertEquals("to open", DriveProblem.WaitsForWifi, syncer.fetch(ensemble, fileId, open = true))
        assertNull("a part that I open waits for no Wi-Fi: I tap it again", onWifi)
        assertEquals("mine", DriveProblem.WaitsForWifi, syncer.fetch(ensemble, fileId, open = false))
        assertEquals("nothing downloads", emptySet<String>(), syncer.downloading.value)
        assertNotNull("mine waits for Wi-Fi to come", onWifi)
    }

    @Test
    fun settingsTurnsItOff() {
        compose.setContent { VoltiTheme { SettingsScreen(onBack = {}) } }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Ensembles").fetchSemanticsNodes().isNotEmpty() }
        compose.openSettingsSection("Ensembles")
        compose.onNodeWithText("Downloads on Wi-Fi only").performClick()
        compose.waitUntil(5_000) { runBlocking { !settings.settings.first().wifiOnly } }
    }

    @Test
    fun thePartSaysItWaitsForWifi() {
        compose.setContent { VoltiTheme { VoltiApp() } }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Your parts").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Your parts").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(name).performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("waits for Wi-Fi", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        // Tapped again: it downloads on mobile data. Here Drive does not know the part, so a problem of Drive shows.
        compose.onNodeWithText(name).performClick()
        compose.waitUntil(20_000) {
            compose.onAllNodesWithText("Google Drive", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "not the same message again",
            compose.onAllNodesWithText("waits for Wi-Fi", substring = true).fetchSemanticsNodes().isEmpty(),
        )
        syncer.consented(null) // A request to sign in, if Google asked for one.
    }
}
