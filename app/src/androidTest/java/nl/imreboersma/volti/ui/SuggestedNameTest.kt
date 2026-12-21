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
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.creditsScan
import nl.imreboersma.volti.data.hasText
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest
import java.util.UUID

/** Milestone 18's "Done when": Rename on a part without my own name opens with the name from its first page. */
@RunWith(AndroidJUnit4::class)
class SuggestedNameTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val db = VoltiDatabase.get(context)
    private val settings = ReaderSettingsStore(context)
    private lateinit var before: NameFormat
    private lateinit var nav: NavHostController
    private val written = mutableListOf<java.io.File>()

    @Before
    fun theDefaultFormat() = runBlocking {
        before = settings.settings.first().nameFormat
        settings.setNameFormat(NameFormat.COMPOSER_TITLE_PART)
    }

    @After
    fun clean() = runBlocking {
        settings.setNameFormat(before)
        written.forEach { it.delete() }
        db.ensembles().all().first().filter { it.name == "Suggest test" }.forEach { ensemble ->
            db.files().all(ensemble.id).forEach { db.files().forgetName(it.scoreKey) } // Names outlive the ensemble.
            db.ensembles().remove(ensemble)
        }
    }

    /** [asset] as a downloaded part named [fileName] in a new ensemble, shown in that ensemble. */
    private fun showPart(asset: String, fileName: String) =
        showPart(instrumentation.context.assets.open(asset).use { it.readBytes() }, fileName)

    private fun showPart(pdf: ByteArray, fileName: String) {
        val md5 = MessageDigest.getInstance("MD5").digest(pdf).joinToString("") { "%02x".format(it) }
        written += Syncer.get(context).fileFor(md5).apply {
            parentFile!!.mkdirs()
            writeBytes(pdf)
        }
        val ensemble = runBlocking {
            val id = db.ensembles().add(
                Ensemble(
                    name = "Suggest test",
                    instrument = "Horn",
                    folderId = "f" + UUID.randomUUID().toString().take(12),
                ),
            )
            db.files().save(
                listOf(
                    EnsembleFile(
                        id,
                        "f" + UUID.randomUUID(),
                        null,
                        fileName,
                        emptyList(),
                        md5,
                        pdf.size.toLong(),
                        localMd5 = md5,
                    ),
                ),
            )
            id
        }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        waitFor(hasText(fileName.removeSuffix(".pdf")))
    }

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun openRename(shown: String) {
        compose.onNodeWithContentDescription("More for $shown").performClick()
        compose.onNodeWithText("Rename").performClick()
    }

    private fun field(label: String, holding: String) =
        hasSetTextAction() and hasText(label) and hasText(holding, substring = true)

    /** The instrument in Volti's language. Dutch writes a voice and an instrument as one word. */
    @Test
    fun theInstrumentIsInVoltisLanguage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun inLanguage(tag: String) = context.createConfigurationContext(
            android.content.res.Configuration(context.resources.configuration).apply {
                setLocales(android.os.LocaleList.forLanguageTags(tag))
            },
        )
        assertEquals("Alto Saxophone", inLanguage("en").instrumentName("alto", "saxophone"))
        assertEquals("Altsaxofoon", inLanguage("nl").instrumentName("alto", "saxophone"))
        assertEquals("Hoorn", inLanguage("nl").instrumentName(null, "horn"))
    }

    @Test
    fun renameOpensWithTheNameFromTheFirstPage() {
        showPart("text/credits.pdf", "scan_0042.pdf")
        openRename("scan_0042")
        waitFor(field("Title", "Farandole"))
        compose.onNode(field("Composer", "Georges Bizet")).assertExists()
        compose.onNode(field("Instrument", "F Horn")).assertExists()
        // Without PDF text (hasText), OCR reads this PDF too.
        compose.onNodeWithText(if (hasText) "From the first page" else "Read from the scan: check it").assertExists()

        // A name of my own, saved. Rename later shows it, and the suggestion never replaces it.
        compose.onNode(field("Title", "Farandole")).performTextReplacement("Farandole 2e")
        compose.onNode(hasText("Rename") and hasClickAction()).performClick()
        waitFor(hasText("Georges Bizet - Farandole 2e - F Horn") and hasSetTextAction().not())
        openRename("Georges Bizet - Farandole 2e - F Horn")
        waitFor(field("Title", "Farandole 2e"))
        Thread.sleep(2_000) // Time for a read, if one wrongly started.
        compose.onNode(field("Title", "Farandole 2e")).assertExists()
    }

    /** A first page without a title gives no name. The file name stays, and Rename stops saying that it reads. */
    @Test
    fun aPageWithoutATitleLeavesTheFileName() {
        showPart("hostile/broken-page.pdf", "Farandole-Hoorn_in_F.pdf")
        openRename("Farandole-Hoorn_in_F")
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Reading the first page…")).fetchSemanticsNodes().isEmpty()
        }
        compose.onNode(field("Title", "Farandole")).assertExists()
        compose.onNode(field("Instrument", "Hoorn in F")).assertExists()
        compose.onNodeWithText("From the file name").assertExists()
    }

    /** OCR read the name from a scan. It can have a wrong letter, so Rename asks me to check it, until I type. */
    @Test
    fun aNameFromAScanAsksMeToCheckIt() {
        showPart(creditsScan(), "scan_0043.pdf")
        openRename("scan_0043")
        waitFor(field("Title", "Farandole"))
        compose.onNodeWithText("Read from the scan: check it").assertExists()
        compose.onNode(field("Composer", "Georges Bizet")).performTextReplacement("")
        compose.onNodeWithText("Read from the scan: check it").assertDoesNotExist()
    }
}
