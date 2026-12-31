package nl.imreboersma.volti.backup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import nl.imreboersma.volti.annotate.AnnotationJump
import nl.imreboersma.volti.annotate.AnnotationSplit
import nl.imreboersma.volti.annotate.AnnotationStroke
import nl.imreboersma.volti.annotate.AnnotationSymbol
import nl.imreboersma.volti.annotate.LineBorders
import nl.imreboersma.volti.annotate.PEN_COLOR
import nl.imreboersma.volti.annotate.PEN_COLORS
import nl.imreboersma.volti.annotate.PenColor
import nl.imreboersma.volti.annotate.STAMPS
import nl.imreboersma.volti.annotate.Symbol
import nl.imreboersma.volti.annotate.TEXT_MARK
import nl.imreboersma.volti.data.CROP_MARGINS
import nl.imreboersma.volti.data.FORGOTTEN
import nl.imreboersma.volti.data.INVERTED
import nl.imreboersma.volti.data.NAME_CORRECTIONS
import nl.imreboersma.volti.data.NAME_FORMAT
import nl.imreboersma.volti.data.NAME_STAMPS
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.TAP_TURNS
import nl.imreboersma.volti.data.TIME_AND_BATTERY
import nl.imreboersma.volti.data.TOOLBAR_PLACE
import nl.imreboersma.volti.data.TOOLBAR_TOOLS
import nl.imreboersma.volti.data.TWO_PAGES
import nl.imreboersma.volti.data.WIFI_ONLY
import nl.imreboersma.volti.data.correctionEntry
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.NameParts
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.PdfStore
import nl.imreboersma.volti.setlist.PieceKey
import nl.imreboersma.volti.setlist.Setlist
import nl.imreboersma.volti.setlist.SetlistEntry
import nl.imreboersma.volti.setlist.SharedPiece
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A backup from one tablet, restored on another: milestone 13's "Done when", without the picker. */
@RunWith(AndroidJUnit4::class)
class BackupsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val opened = mutableListOf<VoltiDatabase>()

    private inner class Tablet(name: String) {
        val db = Room.inMemoryDatabaseBuilder(context, VoltiDatabase::class.java).build().also { opened += it }
        val store = PdfStore(tmp.newFolder(name, "drive")) { Long.MAX_VALUE }
        val prefs: DataStore<Preferences> = PreferenceDataStoreFactory.create(
            scope = scope,
        ) { File(tmp.root, "$name.preferences_pb") }
        val backups = Backups(db, store, Mutex(), prefs)
    }

    @After
    fun tearDown() {
        opened.forEach { it.close() }
        scope.cancel()
    }

    private val pdf = "%PDF-1.4\n% an imported part\n".encodeToByteArray()
    private val pdfMd5 = MessageDigest.getInstance("MD5").digest(pdf).joinToString("") { "%02x".format(it) }

    /** One tablet with one of everything: a Drive ensemble, an imported part, marks, a name, a setlist, settings. */
    private suspend fun Tablet.fill(): Pair<Long, EnsembleFile> {
        val harmonie = db.ensembles().add(Ensemble(name = "Harmonie", instrument = "Horn 1", folderId = "folderAAAAAA"))
        db.ensembles().setColor(harmonie, "Purple")
        val imports = db.ensembles().add(Ensemble(name = "Strijkers", instrument = "Viool 2"))
        store.fileFor(pdfMd5).apply { parentFile!!.mkdirs() }.writeBytes(pdf)
        val drive = EnsembleFile(
            harmonie, "driveFile1", null, "Bolero - Hoorn 1.pdf", listOf("Concert"), "a".repeat(32), 100,
            seenMd5 = "a".repeat(32), mine = true, decided = true,
        )
        val imported = EnsembleFile(
            imports, "local-uuid", null, "Canon.pdf", emptyList(), pdfMd5, pdf.size.toLong(),
            localMd5 = pdfMd5, mine = true, decided = true, imported = true,
        )
        db.files().save(listOf(drive, imported))
        db.files().rename(drive.fileId, "Ravel - Bolero - Hoorn 1", NameParts("Bolero", "Ravel", "Smith", "Hoorn 1"))
        db.annotations().add(
            listOf(AnnotationStroke("s1", drive.scoreKey, 2, PenColor.Red.argb, 3f, byteArrayOf(1, 2, 3))),
        )
        db.annotations().addSymbols(
            listOf(
                AnnotationSymbol("y1", imported.scoreKey, 0, "Fermata", 0.5f, 0.25f, PenColor.Black.argb),
                AnnotationSymbol("t1", drive.scoreKey, 1, TEXT_MARK, 100f, 50f, PenColor.Red.argb, "2x"),
            ),
        )
        db.annotations().addJumps(
            listOf(AnnotationJump("j1", drive.scoreKey, 4, 0.8f, 0.9f, 1, 0.1f, 0.2f, PenColor.Blue.argb)),
        )
        db.annotations().setSplit(AnnotationSplit(drive.scoreKey, 3, 4, 0.4f))
        db.annotations().setLines(LineBorders(drive.scoreKey, "a".repeat(32), 2, "0.1,0.5,0.9"))
        val setlist = db.setlists().add(Setlist(ensembleId = harmonie, name = "Concert", createdAt = 42))
        db.setlists().addPieces(setlist, listOf(PieceKey(imports, imported.fileId), PieceKey(harmonie, drive.fileId)))
        db.setlists().addEntries(
            listOf(SetlistEntry(setlist, 0, "title:a", 2, SharedPiece("Harbour Lights", "Ana Ruiz"))),
        )
        prefs.edit {
            it[CROP_MARGINS] = false
            it[TWO_PAGES] = false
            it[INVERTED] = true
            it[TOOLBAR_PLACE] = "LEFT"
            it[TAP_TURNS] = "EDGES"
            it[WIFI_ONLY] = true
            it[TIME_AND_BATTERY] = false
            it[TOOLBAR_TOOLS] = "UNDO,-PEN,HIGHLIGHTER,TEXT,SYMBOLS,ERASER"
            it[PEN_COLORS] = PenColor.entries.reversed().joinToString(",") { c -> c.name }
            it[STAMPS] = "-Jump," + Symbol.entries.joinToString(",") { s -> s.name }
            it[NAME_FORMAT] = NameFormat.TITLE_PART.name
            it[PEN_COLOR] = PenColor.Blue.argb
            it[FORGOTTEN] = setOf("horn\u0000concert")
            it[NAME_STAMPS] = setOf("archief")
            it[NAME_CORRECTIONS] = setOf(correctionEntry("j0hn sm1th", "John Smith"))
        }
        return harmonie to imported
    }

    private suspend fun Tablet.backUp(): ByteArray = ByteArrayOutputStream().also { out ->
        backups.write { out }
    }.toByteArray()

    private suspend fun Tablet.restore(file: ByteArray) = backups.restore(backups.read(ByteArrayInputStream(file)))

    @Test
    fun everythingIMadeIsBackOnAFreshInstall() = runBlocking {
        val old = Tablet("old")
        old.fill()
        val fresh = Tablet("fresh")
        val summary = fresh.restore(old.backUp())

        assertEquals("what it says it restored", BackupSummary(ensembles = 2, marks = 4, setlists = 1), summary)
        val ensembles = fresh.db.backups().ensembles().associateBy { it.name }
        val harmonie = ensembles.getValue("Harmonie")
        assertEquals(
            "the ensemble, its folder and colour",
            "folderAAAAAA" to "Purple",
            harmonie.folderId to harmonie.color,
        )
        val files = fresh.db.backups().files().associateBy { it.fileId }
        val bolero = files.getValue("driveFile1")
        assertTrue("my Drive part, mine", bolero.mine && bolero.decided)
        assertEquals("with my name for it", "Ravel - Bolero - Hoorn 1", bolero.displayName)
        assertEquals("and its pieces", NameParts("Bolero", "Ravel", "Smith", "Hoorn 1"), bolero.parts)
        assertEquals("not downloaded yet: it comes from Drive", null, bolero.localMd5)
        val canon = files.getValue("local-uuid")
        assertEquals("the imported part, with its PDF", pdfMd5, canon.localMd5)
        assertArrayEquals("the PDF itself", pdf, fresh.store.fileFor(pdfMd5).readBytes())
        val stroke = fresh.db.annotations().forScore(bolero.scoreKey).single()
        assertArrayEquals("the stroke, byte for byte", byteArrayOf(1, 2, 3), stroke.inputs)
        assertEquals(
            "the symbol on the imported part",
            "Fermata",
            fresh.db.annotations().symbolsForScore(canon.scoreKey).single().symbol,
        )
        assertEquals(
            "the text on the Drive part",
            AnnotationSymbol("t1", bolero.scoreKey, 1, TEXT_MARK, 100f, 50f, PenColor.Red.argb, "2x"),
            fresh.db.annotations().symbolsForScore(bolero.scoreKey).single(),
        )
        assertEquals(
            "the jump on the Drive part, both ends",
            AnnotationJump("j1", bolero.scoreKey, 4, 0.8f, 0.9f, 1, 0.1f, 0.2f, PenColor.Blue.argb),
            fresh.db.annotations().jumpsForScore(bolero.scoreKey).single(),
        )
        assertPlaces(fresh, bolero.scoreKey)
        val setlist = fresh.db.backups().setlists().single()
        assertEquals("the setlist, with its ensemble", "Concert" to harmonie.id, setlist.name to setlist.ensembleId)
        assertEquals(
            "its pieces, in order",
            listOf("local-uuid", "driveFile1", "title:a"),
            fresh.db.backups().entries().map { it.fileId },
        )
        assertEquals(
            "a piece that is only a name keeps it",
            SharedPiece("Harbour Lights", "Ana Ruiz"),
            fresh.db.backups().entries().last().name,
        )
        assertSettings(fresh.prefs.data.first())
    }

    /** Where I put lines on the page: of a half turn, and between the lines of music. */
    private suspend fun assertPlaces(tablet: Tablet, score: String) {
        assertEquals(
            "where I put the line of a half turn",
            AnnotationSplit(score, 3, 4, 0.4f),
            tablet.db.annotations().splitsForScore(score).single(),
        )
        assertEquals(
            "where I corrected the lines",
            LineBorders(score, "a".repeat(32), 2, "0.1,0.5,0.9"),
            tablet.db.annotations().linesForScore(score, "a".repeat(32)).single(),
        )
    }

    private fun assertSettings(prefs: Preferences) {
        assertEquals("the switch", false, prefs[CROP_MARGINS])
        assertEquals("two pages off", false, prefs[TWO_PAGES])
        assertEquals("white on black", true, prefs[INVERTED])
        assertEquals("the toolbar at the left", "LEFT", prefs[TOOLBAR_PLACE])
        assertEquals("taps at the edges", "EDGES", prefs[TAP_TURNS])
        assertEquals("downloads on Wi-Fi only", true, prefs[WIFI_ONLY])
        assertEquals("no time and battery", false, prefs[TIME_AND_BATTERY])
        assertEquals("my tools", "UNDO,-PEN,HIGHLIGHTER,TEXT,SYMBOLS,ERASER", prefs[TOOLBAR_TOOLS])
        assertEquals("my colours", PenColor.entries.reversed().joinToString(",") { it.name }, prefs[PEN_COLORS])
        assertEquals("my symbols", "-Jump," + Symbol.entries.joinToString(",") { it.name }, prefs[STAMPS])
        assertEquals("the format of names", NameFormat.TITLE_PART.name, prefs[NAME_FORMAT])
        assertEquals("the pen colour", PenColor.Blue.argb, prefs[PEN_COLOR])
        assertEquals("the forgotten words", setOf("horn\u0000concert"), prefs[FORGOTTEN])
        assertEquals("the stamps Rename leaves out", setOf("archief"), prefs[NAME_STAMPS])
        assertEquals("my corrections", setOf(correctionEntry("j0hn sm1th", "John Smith")), prefs[NAME_CORRECTIONS])
    }

    @Test
    fun theBackupWinsWhereBothHaveTheSameAndTheRestStays() = runBlocking {
        val old = Tablet("old")
        old.fill()
        val file = old.backUp()
        val here = Tablet("here")
        val harmonie = here.db.ensembles().add(
            Ensemble(name = "Harmonie (renamed)", instrument = "Horn 2", folderId = "folderAAAAAA"),
        )
        here.db.files().save(
            listOf(
                EnsembleFile(
                    harmonie,
                    "driveFile1",
                    null,
                    "Bolero - Hoorn 1.pdf",
                    listOf("Concert"),
                    "a".repeat(32),
                    100,
                    localMd5 = "a".repeat(32),
                ),
            ),
        )
        here.db.annotations().add(listOf(AnnotationStroke("mine-here", "file:driveFile1", 0, 0, 1f, byteArrayOf(9))))
        here.restore(file)

        val ensembles = here.db.backups().ensembles()
        assertEquals("the same folder is the same ensemble", 2, ensembles.size)
        assertEquals(
            "its name and instrument from the backup",
            "Harmonie" to "Horn 1",
            ensembles.first { it.id == harmonie }.let { it.name to it.instrument },
        )
        val bolero = here.db.backups().files().first { it.fileId == "driveFile1" }
        assertTrue("mine, as the backup says", bolero.mine)
        assertEquals("the download here stays", "a".repeat(32), bolero.localMd5)
        assertEquals("a mark only here stays", 2, here.db.annotations().forScore("file:driveFile1").size)
    }

    /** I renamed it after the backup. The ensemble that holds its imported parts is the same, not a second copy. */
    @Test
    fun anImportedPartComesBackInTheEnsembleThatHoldsIt() = runBlocking {
        val tablet = Tablet("renamed")
        val (_, imported) = tablet.fill()
        val file = tablet.backUp()
        val strijkers = imported.ensembleId
        tablet.db.ensembles().rename(strijkers, "Strijkorkest Arnhem", "Viool 2")
        tablet.restore(file)
        assertEquals("no second ensemble", 2, tablet.db.backups().ensembles().size)
        assertEquals(
            "the imported part once, where it was",
            listOf(strijkers),
            tablet.db.backups().files().filter { it.fileId == imported.fileId }.map { it.ensembleId },
        )
    }

    /** A newer version that I imported after the backup stays. A restore for a lost setlist does not make it v1. */
    @Test
    fun aNewerImportedVersionStays() = runBlocking {
        val tablet = Tablet("newer")
        val (_, imported) = tablet.fill()
        val file = tablet.backUp()
        val v2 = "%PDF-1.4\n% the same part, corrected\n".encodeToByteArray()
        val v2Md5 = MessageDigest.getInstance("MD5").digest(v2).joinToString("") { "%02x".format(it) }
        tablet.store.fileFor(v2Md5).writeBytes(v2)
        tablet.db.files().save(listOf(imported.copy(md5 = v2Md5, localMd5 = v2Md5, size = v2.size.toLong())))
        tablet.restore(file)
        val canon = tablet.db.backups().files().single { it.fileId == imported.fileId }
        assertEquals("the version here", v2Md5 to v2Md5, canon.md5 to canon.localMd5)
        assertTrue("still mine, from the backup", canon.mine)
    }

    /** Gone from Drive but kept. Drive cannot give it again, so its PDF is in the backup. */
    @Test
    fun aPartGoneFromDriveComesBackWithItsPdf() = runBlocking {
        val old = Tablet("old")
        val (harmonie, _) = old.fill()
        val gone = EnsembleFile(
            harmonie, "goneFile", null, "Old march.pdf", emptyList(), "c".repeat(32), 9,
            localMd5 = pdfMd5, removed = true, mine = true, decided = true,
        )
        old.db.files().save(listOf(gone))
        val fresh = Tablet("fresh")
        fresh.restore(old.backUp())
        assertEquals(
            "the version I kept, here",
            pdfMd5,
            fresh.db.backups().files().first { it.fileId == "goneFile" }.localMd5,
        )
        assertTrue("its PDF", fresh.store.has(pdfMd5))
    }

    /** A piece of a removed ensemble waits until I add its folder again. A restore does not remove it. */
    @Test
    fun aPieceWaitingForItsEnsembleStays() = runBlocking {
        val tablet = Tablet("waiting")
        tablet.fill()
        val setlist = tablet.db.backups().setlists().single()
        tablet.db.setlists().addPieces(setlist.id, listOf(PieceKey(999, "fromARemovedEnsemble")))
        tablet.restore(tablet.backUp())
        assertTrue(
            "still in the setlist",
            tablet.db.backups().entries().any { it.fileId == "fromARemovedEnsemble" },
        )
    }

    /** A name that I picked a part for, in the backup: a restore does not bring the name back next to the part. */
    @Test
    fun aNameIPickedAPartForDoesntComeBack() = runBlocking {
        val tablet = Tablet("named")
        tablet.fill()
        val setlist = tablet.db.backups().setlists().single().id
        val dao = tablet.db.setlists()
        dao.pickPart(setlist, PieceKey(0, "title:a"), PieceKey(999, "picked"))
        val backup = tablet.backUp()
        dao.removePiece(setlist, PieceKey(999, "picked")) // Here, the name again, as before the pick.
        dao.addEntries(listOf(SetlistEntry(setlist, 0, "title:a", 9, SharedPiece("Harbour Lights"))))
        tablet.restore(backup)
        assertEquals(
            "the part of the backup, and no name",
            listOf("local-uuid", "driveFile1", "picked"),
            dao.fileIds(setlist),
        )
    }

    @Test
    fun aVersionThatIsntAnMd5RefusesTheFile() = runBlocking {
        val content = BackupContent(
            BACKUP_FORMAT,
            0,
            ensembles = listOf(BackupEnsemble(1, "E", "Horn")),
            files = listOf(BackupFile(1, "f", name = "x.pdf", md5 = "../../escape", size = 1, imported = true)),
        )
        refused(BackupProblem.NotABackup, zip(BACKUP_JSON to encodeBackup(content).encodeToByteArray()))
    }

    @Test
    fun aPdfThatIsntWhatItsNameSaysRefusesTheFile() = runBlocking {
        val zip = zip(
            BACKUP_JSON to encodeBackup(BackupContent(BACKUP_FORMAT, 0)).encodeToByteArray(),
            "pdfs/${"b".repeat(32)}.pdf" to pdf,
        )
        refused(BackupProblem.NotABackup, zip)
    }

    @Test
    fun aBackupFromANewerVoltiIsRefused() = runBlocking {
        refused(BackupProblem.Newer, zip(BACKUP_JSON to """{"format": ${BACKUP_FORMAT + 1}}""".encodeToByteArray()))
    }

    /** A backup without a format of names, or with one from a newer Volti, leaves the one I chose here. */
    @Test
    fun aFormatOfNamesTheBackupDoesNotHaveStays() = runBlocking {
        val tablet = Tablet("here")
        tablet.prefs.edit { it[NAME_FORMAT] = NameFormat.TITLE_PART.name }
        for (format in listOf(null, "FROM_A_NEWER_VOLTI")) {
            val content = BackupContent(BACKUP_FORMAT, 0, settings = BackupSettings(nameFormat = format))
            tablet.restore(zip(BACKUP_JSON to encodeBackup(content).encodeToByteArray()))
            assertEquals("$format", NameFormat.TITLE_PART.name, tablet.prefs.data.first()[NAME_FORMAT])
        }
    }

    /** A backup without a place of the toolbar, or with one from a newer Volti, leaves the one I chose here. */
    @Test
    fun aToolbarPlaceTheBackupDoesNotHaveStays() = runBlocking {
        val tablet = Tablet("here")
        tablet.prefs.edit { it[TOOLBAR_PLACE] = "RIGHT" }
        for (place in listOf(null, "TOP")) {
            val content = BackupContent(BACKUP_FORMAT, 0, settings = BackupSettings(toolbarPlace = place))
            tablet.restore(zip(BACKUP_JSON to encodeBackup(content).encodeToByteArray()))
            assertEquals("$place", "RIGHT", tablet.prefs.data.first()[TOOLBAR_PLACE])
        }
    }

    /** A backup without taps, or with taps from a newer Volti, leaves the ones I chose here. */
    @Test
    fun tapTurnsTheBackupDoesNotHaveStay() = runBlocking {
        val tablet = Tablet("here")
        tablet.prefs.edit { it[TAP_TURNS] = "OFF" }
        for (taps in listOf(null, "CORNERS")) {
            val content = BackupContent(BACKUP_FORMAT, 0, settings = BackupSettings(tapTurns = taps))
            tablet.restore(zip(BACKUP_JSON to encodeBackup(content).encodeToByteArray()))
            assertEquals("$taps", "OFF", tablet.prefs.data.first()[TAP_TURNS])
        }
    }

    /** Tools from a newer Volti: the ones that this Volti does not know are left out, the rest come back. */
    @Test
    fun toolsThatThisVoltiDoesNotKnowAreLeftOut() = runBlocking {
        val tablet = Tablet("here")
        val content = BackupContent(BACKUP_FORMAT, 0, settings = BackupSettings(toolbarTools = "METRONOME,-PEN,UNDO"))
        tablet.restore(zip(BACKUP_JSON to encodeBackup(content).encodeToByteArray()))
        assertEquals(
            "-PEN,UNDO,HIGHLIGHTER,TEXT,SYMBOLS,ERASER",
            tablet.prefs.data.first()[TOOLBAR_TOOLS],
        )
    }

    /** The clean-up removed a PDF after the backup started. The backup still keeps the rest. */
    @Test
    fun aPdfGoneDuringTheBackupIsLeftOut() = runBlocking {
        val old = Tablet("old")
        old.fill()
        val file = ByteArrayOutputStream().also { out ->
            old.backups.write {
                old.store.fileFor(pdfMd5).delete()
                out
            }
        }.toByteArray()
        val fresh = Tablet("fresh")
        assertEquals("everything else", 2, fresh.restore(file).ensembles)
    }

    @Test
    fun aNewerBackupIsRefusedBeforeItsPdfsAreRead() = runBlocking {
        val zip = zip(
            BACKUP_JSON to """{"format": ${BACKUP_FORMAT + 1}}""".encodeToByteArray(),
            "pdfs/${"b".repeat(32)}.pdf" to pdf, // Not what its name says. If Volti reads it, it is no backup at all.
        )
        refused(BackupProblem.Newer, zip)
    }

    @Test
    fun anyOtherFileIsNotABackup() = runBlocking {
        refused(BackupProblem.NotABackup, pdf)
    }

    private suspend fun refused(problem: BackupProblem, file: ByteArray) {
        val tablet = Tablet("refusing")
        try {
            tablet.backups.read(ByteArrayInputStream(file))
            fail("read a file it should refuse")
        } catch (e: BackupRejected) {
            assertEquals("why", problem, e.problem)
        }
        assertTrue("nothing restored", tablet.db.backups().ensembles().isEmpty())
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
    }.toByteArray()
}
