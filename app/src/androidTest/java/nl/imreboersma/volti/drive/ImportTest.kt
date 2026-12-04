package nl.imreboersma.volti.drive

import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.EnsembleFiles
import nl.imreboersma.volti.ImportInto
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.annotate.AnnotationSymbol
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.localKey
import nl.imreboersma.volti.fromAnotherApp
import nl.imreboersma.volti.setlist.PieceKey
import nl.imreboersma.volti.setlist.Setlist
import nl.imreboersma.volti.sharedPdfs
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/**
 * A PDF from the device is a score like a Drive file. Volti lists it, opens it, takes a new version of it and deletes
 * it with all that belongs to it.
 */
@RunWith(AndroidJUnit4::class)
class ImportTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = VoltiDatabase.get(context)
    private val syncer = Syncer.get(context)

    /** The PDFs as another app would have them, written for this test. They go with it. */
    private val sources = mutableListOf<java.io.File>()

    private fun pdf(pages: Int): ByteArray {
        val doc = PdfDocument()
        repeat(pages) { i ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            page.canvas.drawRect(100f, 100f, 150f + 40f * i, 300f, Paint().apply { color = Color.BLACK })
            doc.finishPage(page)
        }
        return ByteArrayOutputStream().also { doc.writeTo(it) }.toByteArray().also { doc.close() }
    }

    private fun ensemble() = runBlocking { db.ensembles().add(Ensemble(name = "Import test", instrument = "Horn")) }

    /** Copied as from another app, then imported. Returns the PDFs that were not imported, with the reason. */
    private fun import(ensemble: Long, files: List<Pair<String, ByteArray>>, replace: Boolean = false) = runBlocking {
        val uris = files.map { (name, bytes) ->
            Uri.fromFile(
                java.io.File(context.cacheDir, name).apply { writeBytes(bytes) }.also { sources += it },
            )
        }
        val received = syncer.imports.receive(uris).await()
        received.problems + syncer.imports.import(ensemble, emptyList(), received, replace).await()
    }

    private fun import(ensemble: Long, name: String, bytes: ByteArray, replace: Boolean = false) =
        import(ensemble, listOf(name to bytes), replace)

    private fun files(ensemble: Long) = runBlocking { db.files().all(ensemble) }

    /** The name that I gave the part with key [fileKey], as stored. Null when there is none. */
    private fun nameOf(fileKey: String): String? =
        db.openHelper.readableDatabase.query("SELECT name FROM file_name WHERE fileKey = ?", arrayOf(fileKey)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    @After
    fun clean() = runBlocking {
        sources.forEach { it.delete() }
        db.ensembles().all().first().filter { it.name == "Import test" }.forEach { ensemble ->
            // Setlists now stay after their ensemble goes. The setlists of this test go with it.
            db.setlists().forEnsemble(ensemble.id).first().forEach { db.setlists().remove(it.id) }
            // As when I remove an ensemble. Its imports' marks, names and PDFs go too, and do not stay on my tablet.
            syncer.remove(ensemble)
        }
    }

    @Test
    fun anImportedPdfIsListedAndOpens() {
        val ensemble = ensemble()
        assertEquals(
            "nothing refused",
            emptyList<Pair<String, Rejection>>(),
            import(ensemble, "Quartet.pdf", pdf(pages = 2)),
        )
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        compose.runOnUiThread { nav.navigate(EnsembleFiles(ensemble)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Quartet").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Quartet").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Page 1 of 2"))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun aSharedPdfGoesIntoTheEnsembleAndFolderIPick() {
        val ensemble = ensemble()
        import(ensemble, "Already.pdf", pdf(pages = 1)) // So the ensemble has a folder to go into: none, the top.
        val shared = Uri.parse("content://nl.imreboersma.volti.test.sharing/Shared%20part.pdf") // As Gmail would.
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav, shared = flowOf(listOf(shared))) } // As MainActivity shows it.
        }
        compose.waitUntil(
            10_000,
        ) { compose.onAllNodesWithText("Into which ensemble?").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Import test").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Import here").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("1 PDF to import into Import test").assertExists()
        compose.onNodeWithText("Import here").performClick()
        compose.waitUntil(10_000) { files(ensemble).size == 2 }
        assertEquals(
            "the shared PDF next to the one already there",
            listOf("Already.pdf", "Shared part.pdf"),
            files(ensemble).map { it.name }.sorted(),
        )
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Import here").fetchSemanticsNodes().isEmpty() }
        compose.runOnUiThread { nav.popBackStack() } // Back goes to the library, not to the question.
        // Its title is always in view. Add an ensemble can be below the setlists in a low window.
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Library").fetchSemanticsNodes().isNotEmpty() }
    }

    /** The tablet turned while a share copied. The screen that started it went, but the question still comes. */
    @Test
    fun aShareCopiedWithoutAScreenStillAsks() {
        ensemble()
        val share = flowOf(
            listOf(
                Uri.parse("content://nl.imreboersma.volti.test.sharing/Stalled.pdf"),
                Uri.parse("content://nl.imreboersma.volti.test.sharing/Shared part.pdf"),
            ),
        )
        var screen by mutableIntStateOf(1) // 1: the screen that gets the share, 2: none, 3: the screen made again.
        val real = syncer.stallMs
        syncer.stallMs = 2_000 // The copy outlasts the screen that started it.
        try {
            compose.setContent {
                VoltiTheme {
                    key(screen) {
                        val shared = if (screen == 1) share else emptyFlow()
                        if (screen != 2) VoltiApp(rememberNavController(), shared = shared)
                    }
                }
            }
            compose.waitForIdle()
            screen = 2
            compose.waitUntil(10_000) { syncer.imports.shared.value.isNotEmpty() }
        } finally {
            syncer.stallMs = real
        }
        screen = 3
        compose.waitUntil(
            10_000,
        ) { compose.onAllNodesWithText("Into which ensemble?").fetchSemanticsNodes().isNotEmpty() }
    }

    /** Back on the question says no to all of it. The copies go, not only the screen. */
    @Test
    fun backOnTheQuestionLetsTheCopiesGo() {
        ensemble()
        val shared = Uri.parse("content://nl.imreboersma.volti.test.sharing/Shared part.pdf")
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav, shared = flowOf(listOf(shared))) } // As MainActivity shows it.
        }
        compose.waitUntil(
            10_000,
        ) { compose.onAllNodesWithText("Into which ensemble?").fetchSemanticsNodes().isNotEmpty() }
        val batch = nav.currentBackStackEntry!!.toRoute<ImportInto>().batch
        assertTrue("copied in", runBlocking { Syncer.get(context).imports.received(batch) } != null)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000) { runBlocking { Syncer.get(context).imports.received(batch) } == null }
    }

    @Test
    fun onlyAnotherAppsFilesAreTakenFromAShare() {
        assertTrue(
            "another app's file is taken",
            fromAnotherApp(context, Uri.parse("content://nl.imreboersma.volti.test.sharing/a.pdf")),
        )
        // A path, or Volti's own provider. Volti could read these files, but the sender could not.
        assertFalse(
            "a path is not taken",
            fromAnotherApp(context, Uri.fromFile(java.io.File(context.filesDir, "drive/x.pdf"))),
        )
        assertFalse(
            "Volti's own provider is not taken",
            fromAnotherApp(context, Uri.parse("content://${context.packageName}.androidx-startup/x.pdf")),
        )
    }

    @Test
    fun anOpenWithOrAShareHandsOverItsPdfs() {
        val a = Uri.parse("content://x/a.pdf")
        val b = Uri.parse("content://x/b.pdf")
        assertEquals("Open with hands over its PDF", listOf(a), sharedPdfs(Intent(Intent.ACTION_VIEW, a)))
        assertEquals(
            "a share hands over its PDF",
            listOf(a),
            sharedPdfs(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, a)),
        )
        assertEquals(
            "a share of two hands over both",
            listOf(a, b),
            sharedPdfs(
                Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(a, b)),
            ),
        )
        assertEquals(
            "no PDFs from an intent that shares none",
            emptyList<Uri>(),
            sharedPdfs(Intent(Intent.ACTION_MAIN)),
        )
    }

    @Test
    fun aFolderComesWithItsSubfoldersAndTheMarksMadeOnItsPdfs() {
        val ensemble = ensemble()
        val inFolder = pdf(pages = 1)
        val md5 = java.security.MessageDigest.getInstance("MD5").digest(inFolder).joinToString("") { "%02x".format(it) }
        // Marked before, when Volti read the folder in place.
        val mark = "old-" + java.util.UUID.randomUUID()
        runBlocking {
            db.annotations().addSymbols(
                listOf(AnnotationSymbol(mark, localKey(md5), 0, "Fermata", 1f, 1f, 0)),
            )
        }
        val uris = listOf("Overture.pdf" to inFolder, "Suite.pdf" to pdf(pages = 2)).map { (name, bytes) ->
            Uri.fromFile(java.io.File(context.cacheDir, name).apply { writeBytes(bytes) }.also { sources += it })
        }
        runBlocking {
            val received = syncer.imports.receive(uris, listOf(listOf("Concert"), listOf("Concert", "Encores"))).await()
            syncer.imports.import(ensemble, listOf("Season"), received, replace = false).await()
            assertTrue("the batch goes once imported", syncer.imports.received(received.batch) == null)
        }
        val byName = files(ensemble).associateBy { it.name }
        assertEquals(
            "the top PDF under the folder I picked",
            listOf("Season", "Concert"),
            byName.getValue("Overture.pdf").folders,
        )
        assertEquals(
            "the PDF in a subfolder keeps that subfolder",
            listOf("Season", "Concert", "Encores"),
            byName.getValue("Suite.pdf").folders,
        )
        val overture = byName.getValue("Overture.pdf")
        assertEquals(
            "the mark made in place comes along",
            listOf(mark),
            runBlocking { db.annotations().symbolsForScore(overture.scoreKey) }.map { it.id },
        )
    }

    @Test
    fun aBatchThatCantBeReadIsGone() = runBlocking {
        val received = syncer.imports.receive(emptyList()).await()
        val file = java.io.File(context.filesDir, "drive-incoming/${received.batch}")
        assertTrue("the batch written to the device", file.isFile)
        file.writeText("{ half a batch") // A process that ended mid-write, before Volti wrote batches whole.
        assertEquals("half a batch is no batch", null, syncer.imports.received(received.batch))
    }

    @Test
    fun replacedTheMarksMadeOnThatPdfInPlaceComeAlong() {
        val ensemble = ensemble()
        import(ensemble, "Hoorn 2.pdf", pdf(pages = 1))
        val again = pdf(pages = 2)
        val md5 = java.security.MessageDigest.getInstance("MD5").digest(again).joinToString("") { "%02x".format(it) }
        val mark = "inPlace-" + java.util.UUID.randomUUID()
        runBlocking {
            db.annotations().addSymbols(
                listOf(AnnotationSymbol(mark, localKey(md5), 0, "Fermata", 1f, 1f, 0)),
            )
        }
        import(ensemble, "Hoorn 2.pdf", again, replace = true)
        val file = files(ensemble).single()
        assertEquals(
            "the mark made in place comes along",
            listOf(mark),
            runBlocking { db.annotations().symbolsForScore(file.scoreKey) }.map { it.id },
        )
    }

    @Test
    fun theSameNameReplacedIsANewVersionUnderMyMarks() {
        val ensemble = ensemble()
        import(ensemble, "Part.pdf", pdf(pages = 1))
        val first = files(ensemble).single()
        runBlocking { db.files().opened(ensemble, first.fileId, first.localMd5!!) }

        import(ensemble, "Part.pdf", pdf(pages = 2), replace = true)
        val now = files(ensemble).single()
        assertEquals(
            "the same score, so its marks and setlist places stay",
            first.fileId,
            now.fileId,
        ) // The same score, so its marks and setlist places stay,
        assertTrue("told it changed under them", now.changed) // and Volti tells me that it changed under them.

        import(ensemble, "Part.pdf", pdf(pages = 3), replace = false) // Keep both: one more, under a name of its own.
        assertEquals(
            "keep both: the second under a name of its own",
            listOf("Part (2).pdf", "Part.pdf"),
            files(ensemble).map { it.name }.sorted(),
        )
    }

    /** I deleted the file while its new version was on its way. The new version arrives, not nothing. */
    @Test
    fun aFileDeletedWhileItsNewVersionImportsComesBack() {
        val ensemble = ensemble()
        import(ensemble, "Part.pdf", pdf(pages = 1))
        val old = files(ensemble).single()
        runBlocking {
            db.deleteImported(old)
            db.saveImported(old.copy(md5 = "new", localMd5 = "new"), marksFrom = localKey("new"), replacing = true)
        }
        assertEquals("the new version is here", listOf("new"), files(ensemble).map { it.md5 })
    }

    @Test
    fun whatIsNoPdfIsSaidAndTheRestComesIn() {
        val ensemble = ensemble()
        val problems = import(
            ensemble,
            listOf("Notes.txt" to "not a score".toByteArray(), "Good.pdf" to pdf(pages = 1)),
        )
        assertEquals("the text file refused, as no PDF", listOf("Notes.txt" to Rejection.NotAPdf), problems)
        assertEquals("the PDF came in", listOf("Good.pdf"), files(ensemble).map { it.name })
    }

    @Test
    fun aDeletedImportLeavesItsSetlistsAndTakesItsMarks() {
        val ensemble = ensemble()
        import(ensemble, "Gone.pdf", pdf(pages = 1))
        val file = files(ensemble).single()
        val setlist = runBlocking {
            db.setlists().add(Setlist(ensembleId = ensemble, name = "Concert", createdAt = 1)).also {
                db.setlists().setPieces(it, listOf(file.fileId).map { PieceKey(ensemble, it) })
            }
        }
        runBlocking {
            db.annotations().addSymbols(
                listOf(AnnotationSymbol("s", file.scoreKey, 0, "Fermata", 1f, 1f, 0)),
            )
        }

        runBlocking { syncer.delete(file) }

        assertTrue("the score is gone", files(ensemble).isEmpty())
        assertTrue("the setlist kept, without the score", runBlocking { db.setlists().fileIds(setlist) }.isEmpty())
        assertTrue("its marks went with it", runBlocking { db.annotations().symbolsForScore(file.scoreKey) }.isEmpty())
        assertTrue("the PDF went with it", !syncer.fileFor(file.md5).exists())
    }

    /** An app that stalls delays only its own PDF. That PDF counts as unreadable, and the next one arrives. */
    @Test
    fun aStalledAppHoldsUpOnlyItsOwnPdf() = runBlocking {
        val real = syncer.stallMs
        syncer.stallMs = 2_000
        val received = try {
            syncer.imports.receive(
                listOf(
                    Uri.parse("content://nl.imreboersma.volti.test.sharing/Stalled.pdf"),
                    Uri.parse("content://nl.imreboersma.volti.test.sharing/Fine.pdf"),
                ),
            ).await()
        } finally {
            syncer.stallMs = real
        }
        assertEquals(
            "the stalled PDF counts as unreadable",
            listOf("Stalled.pdf" to Rejection.Unreadable),
            received.problems,
        )
        assertEquals("the next PDF came in", listOf("Fine.pdf"), received.incoming.map { it.name })
        syncer.imports.discard(received)
    }

    /** A full device stays full. The import stops at the first PDF that does not fit, and Volti tells me for each. */
    @Test
    fun aFullDeviceStopsTheImportAtTheFirstPdfThatDoesntFit() {
        val ensemble = ensemble()
        val real = syncer.freeBytes
        var asked = 0
        // Full for the first PDF only. An import that tried the rest would import them.
        syncer.freeBytes = { if (asked++ == 0) KEEP_FREE_BYTES - 1 else Long.MAX_VALUE }
        val problems = try {
            import(ensemble, listOf("One.pdf" to pdf(1), "Two.pdf" to pdf(2), "Three.pdf" to pdf(3)))
        } finally {
            syncer.freeBytes = real
        }
        assertEquals(
            "each PDF told it doesn't fit",
            listOf("One.pdf", "Two.pdf", "Three.pdf").map { it to Rejection.NoSpace },
            problems,
        )
        assertTrue("nothing taken in", files(ensemble).isEmpty())
    }

    /** A removed ensemble's imports cannot come back, so their marks and names do not either. They go, not stay. */
    @Test
    fun aRemovedEnsembleTakesItsImportsMarksAndNamesButNotDrives() {
        val ensemble = ensemble()
        import(ensemble, "Gone.pdf", pdf(pages = 1))
        val imported = files(ensemble).single()
        val drive = imported.copy(fileId = "drive-" + System.nanoTime(), imported = false) // A Drive part beside it.
        runBlocking {
            db.files().save(listOf(drive))
            listOf(imported, drive).forEach {
                db.annotations().addSymbols(
                    listOf(AnnotationSymbol("s-" + it.fileId, it.scoreKey, 0, "Fermata", 1f, 1f, 0)),
                )
                db.files().rename(it.fileId, "Mine")
            }
            syncer.remove(db.ensembles().get(ensemble)!!)
        }
        assertTrue(
            "an import's marks went",
            runBlocking { db.annotations().symbolsForScore(imported.scoreKey) }.isEmpty(),
        )
        assertFalse(
            "a Drive part's marks stay for when the folder comes back",
            runBlocking { db.annotations().symbolsForScore(drive.scoreKey) }.isEmpty(),
        )
        assertEquals("an import's name went", null, nameOf(imported.scoreKey))
        assertEquals("a Drive part's name stays for when the folder comes back", "Mine", nameOf(drive.scoreKey))
        runBlocking {
            // Not left behind by this test.
            db.annotations().removeScore(drive.scoreKey)
            db.files().forgetName(drive.scoreKey)
        }
    }
}
