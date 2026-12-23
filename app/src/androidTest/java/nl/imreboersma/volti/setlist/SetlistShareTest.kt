package nl.imreboersma.volti.setlist

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.SetlistPieces
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.NameParts
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Share sends the setlist as a file that the other app can read, and a message that lists its pieces (#136). */
@RunWith(AndroidJUnit4::class)
class SetlistShareTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private val file = "share" + UUID.randomUUID().toString().take(12)

    @After
    fun clean() = runBlocking {
        val db = VoltiDatabase.get(context)
        db.files().rename(file, null) // My name stays after the ensemble is gone, as marks do.
        db.ensembles().all().first().filter { it.name == ENSEMBLE }.forEach { ensemble ->
            db.setlists().forEnsemble(ensemble.id).first().forEach { db.setlists().remove(it.id) }
            db.ensembles().remove(ensemble)
        }
    }

    @Test
    fun shareSendsTheSetlistAsAFileWithAList() {
        val db = VoltiDatabase.get(context)
        val setlist = runBlocking {
            val ensemble = db.ensembles().add(
                Ensemble(name = ENSEMBLE, instrument = "Horn", folderId = "f" + UUID.randomUUID().toString().take(12)),
            )
            val parts = NameParts("Harbour Lights", "Ana Ruiz", instrument = "Horn 1")
            db.files().save(listOf(EnsembleFile(ensemble, file, null, "one.pdf", emptyList(), "0".repeat(32), 1)))
            db.files().rename(file, "Ana Ruiz - Harbour Lights - Horn 1", parts) // My name for it, from Rename.
            db.setlists().add(Setlist(ensembleId = ensemble, name = "Spring concert", createdAt = 1))
                .also { db.setlists().addPieces(it, listOf(PieceKey(ensemble, file))) }
        }
        // The chooser does not open: the monitor stops it and keeps its intent.
        val choosers = mutableListOf<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CHOOSER) return null
                synchronized(choosers) { choosers += intent }
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            lateinit var nav: NavHostController
            compose.setContent {
                nav = rememberNavController()
                VoltiTheme { VoltiApp(nav) }
            }
            compose.runOnUiThread { nav.navigate(SetlistPieces(setlist)) }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("Harbour Lights", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            share()
            compose.waitUntil(10_000) { synchronized(choosers) { choosers.size == 1 } }
            share() // Again: the file of the share before is gone.
            compose.waitUntil(10_000) { synchronized(choosers) { choosers.size == 2 } }

            val send = choosers.last().getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
            assertTrue("read access", send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals("one file", 1, File(context.cacheDir, "shared").list()?.size)
            assertEquals("the list", "Spring concert:\n1. Harbour Lights", send.getStringExtra(Intent.EXTRA_TEXT))
            val uri = send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
            assertEquals("the file's name", "Spring concert.volti", uri.lastPathSegment)
            assertEquals("JSON to the other app", "application/json", context.contentResolver.getType(uri))
            val text = context.contentResolver.openInputStream(uri)!!.use { it.reader().readText() }
            assertEquals(
                "the file read back",
                SharedSetlist(
                    SHARED_SETLIST_FORMAT,
                    "Spring concert",
                    listOf(SharedPiece("Harbour Lights", "Ana Ruiz")),
                ),
                readSharedSetlist(text.encodeToByteArray()),
            )
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    private fun share() {
        compose.onNodeWithContentDescription("More for Spring concert").performClick()
        compose.onNodeWithText("Share").performClick()
    }
}

private const val ENSEMBLE = "Share test"
