package nl.imreboersma.volti.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.EnsembleFiles
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.NameLearning
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.creditsScan
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** #114 and #115: Rename learns from a name I correct on one scan, and the next scan gets it right. */
@RunWith(AndroidJUnit4::class)
class NameLearningTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = VoltiDatabase.get(context)
    private val settings = ReaderSettingsStore(context)
    private val learning = NameLearning(context)
    private val written = mutableListOf<File>()
    private lateinit var before: NameFormat
    private lateinit var nav: NavHostController

    @Before
    fun theDefaultFormat() = runBlocking {
        before = settings.settings.first().nameFormat
        settings.setNameFormat(NameFormat.COMPOSER_TITLE_PART)
        learning.forgetStamp(STAMP.lowercase())
    }

    @After
    fun clean() = runBlocking {
        settings.setNameFormat(before)
        learning.forgetStamp(STAMP.lowercase())
        db.ensembles().all().first().filter { it.name == "Learning test" }.forEach { ensemble ->
            db.files().all(ensemble.id).forEach { db.files().forgetName(it.scoreKey) }
            db.ensembles().remove(ensemble)
        }
        written.forEach { it.delete() }
    }

    /** A downloaded scan of [title] with the stamp on it, named [fileName]. */
    private fun scan(ensemble: Long, title: String, fileName: String): EnsembleFile {
        val pdf = creditsScan(title, stamp = STAMP)
        val md5 = MessageDigest.getInstance("MD5").digest(pdf).joinToString("") { "%02x".format(it) }
        written += Syncer.get(context).fileFor(md5).apply {
            parentFile!!.mkdirs()
            writeBytes(pdf)
        }
        return EnsembleFile(
            ensemble,
            "f" + UUID.randomUUID(),
            null,
            fileName,
            emptyList(),
            md5,
            pdf.size.toLong(),
            localMd5 = md5,
        )
    }

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(20_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun field(label: String, holding: String) =
        hasSetTextAction() and hasText(label) and hasText(holding, substring = true)

    @Test
    fun theNextScanHasWhatICorrected() {
        val ensemble = runBlocking {
            val id = db.ensembles().add(
                Ensemble(name = "Learning test", instrument = "Horn", folderId = "f" + UUID.randomUUID()),
            )
            db.files().save(
                listOf(scan(id, "Farandole", "Farandole - Hoorn 1.pdf"), scan(id, "Carmen", "Carmen - Hoorn 1.pdf")),
            )
            id
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        waitFor(hasText("Farandole - Hoorn 1"))

        // The stamp is larger than the title, so Rename takes it as the title. I type the title.
        compose.onNodeWithContentDescription("More for Farandole - Hoorn 1").performClick()
        compose.onNodeWithText("Rename").performClick()
        // Rename shows it with the capitals of a title (#113).
        waitFor(field("Title", "Orkest Archief Zuid"))
        compose.onNode(field("Title", "Orkest Archief Zuid")).performTextReplacement("Farandole")
        compose.onNode(hasText("Rename") and hasClickAction()).performClick()
        waitFor(hasText("Georges Bizet - Farandole - F Horn") and hasSetTextAction().not())

        // The next scan: the stamp is left out, so the title is the title.
        compose.onNodeWithContentDescription("More for Carmen - Hoorn 1").performClick()
        compose.onNodeWithText("Rename").performClick()
        waitFor(field("Title", "Carmen"))
        waitFor(field("Composer", "Georges Bizet"))
    }

    private companion object {
        const val STAMP = "ORKEST ARCHIEF ZUID"
    }
}
