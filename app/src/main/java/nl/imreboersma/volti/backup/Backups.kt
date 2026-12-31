package nl.imreboersma.volti.backup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.annotate.AnnotationJump
import nl.imreboersma.volti.annotate.AnnotationSplit
import nl.imreboersma.volti.annotate.AnnotationStroke
import nl.imreboersma.volti.annotate.AnnotationSymbol
import nl.imreboersma.volti.annotate.LineBorders
import nl.imreboersma.volti.annotate.MarkWrites
import nl.imreboersma.volti.annotate.PEN_COLOR
import nl.imreboersma.volti.annotate.PEN_COLORS
import nl.imreboersma.volti.annotate.PenColor
import nl.imreboersma.volti.annotate.STAMPS
import nl.imreboersma.volti.annotate.colorsOf
import nl.imreboersma.volti.annotate.stampName
import nl.imreboersma.volti.annotate.stampsOf
import nl.imreboersma.volti.data.CROP_MARGINS
import nl.imreboersma.volti.data.FORGOTTEN
import nl.imreboersma.volti.data.HALF_PAGE_TURNS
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
import nl.imreboersma.volti.data.TapTurns
import nl.imreboersma.volti.data.ToolbarPlace
import nl.imreboersma.volti.data.ToolbarTool
import nl.imreboersma.volti.data.WIFI_ONLY
import nl.imreboersma.volti.data.correctionOf
import nl.imreboersma.volti.data.stored
import nl.imreboersma.volti.data.withCorrections
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.FileName
import nl.imreboersma.volti.db.NameParts
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.shownColor
import nl.imreboersma.volti.drive.DownloadRejected
import nl.imreboersma.volti.drive.PdfStore
import nl.imreboersma.volti.drive.Rejection
import nl.imreboersma.volti.setlist.Setlist
import nl.imreboersma.volti.setlist.SetlistEntry
import nl.imreboersma.volti.setlist.SharedPiece
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** The count of what a backup holds. Volti shows it before a restore, and after a backup or a restore. */
data class BackupSummary(val ensembles: Int, val marks: Int, val setlists: Int)

/** A backup that Volti read and checked, with its PDFs copied beside the store, until I choose Restore or not. */
class PendingRestore internal constructor(
    internal val content: BackupContent,
    internal val strokes: List<AnnotationStroke>,
    internal val pdfs: Map<String, File>,
) {
    val summary get() = summary(content, strokes.size)
}

/**
 * Backs up everything that I made into one .volti file. Restores one and merges it into what is here. Where both
 * have the same thing, the backup wins. A backup file is untrusted input, like a PDF. Volti reads it within limits,
 * checks every field, checks every PDF in it as for an import, and writes nothing by a name that it gives.
 */
class Backups(
    private val db: VoltiDatabase,
    private val store: PdfStore,
    private val storeLock: Mutex,
    private val prefs: DataStore<Preferences>,
) {
    /** Writes the backup to what [open] opens, after all is read. A failure before that does not change the file. */
    suspend fun write(open: () -> OutputStream): BackupSummary = withContext(Dispatchers.IO) {
        MarkWrites.flush() // A mark made just now is in it.
        val (content, strokes) = snapshot()
        val text = encodeBackup(content).encodeToByteArray()
        val pdfs = notInDrive(content).associateWith(store::fileFor).filterValues(File::isFile)
        // A backup that Restore would refuse is worse than none. I would see it only on the day that I need it.
        if (text.size > MAX_JSON_BYTES || !strokesFit(strokes) || pdfs.size + 2 > MAX_ENTRIES) {
            throw BackupRejected(
                BackupProblem.TooLarge,
                "Too large to read back: ${text.size} bytes, ${strokes.size} strokes, ${pdfs.size} PDFs",
            )
        }
        ZipOutputStream(open().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(BACKUP_JSON))
            zip.write(text)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(BACKUP_STROKES))
            writeStrokes(zip, strokes)
            zip.closeEntry()
            for ((md5, pdf) in pdfs) {
                // A clean-up removed it since then. Its part is gone, and the rest is still in the backup.
                val input = opened(pdf) ?: continue
                zip.putNextEntry(ZipEntry("pdfs/$md5.pdf"))
                input.use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        summary(content, strokes.size)
    }

    /** Reads and checks the backup in [input]. Nothing changes here until [restore]. */
    suspend fun read(input: InputStream): PendingRestore = withContext(Dispatchers.IO) {
        val pdfs = mutableMapOf<String, File>()
        var read = false
        try {
            readZip(input, pdfs).also { read = true }
        } catch (e: ZipException) {
            throw BackupRejected(BackupProblem.NotABackup, "Not a zip", e)
        } catch (e: IllegalArgumentException) { // For example, the name of a zip entry that is not text.
            throw BackupRejected(BackupProblem.NotABackup, "Can't read the zip", e)
        } finally {
            if (!read) pdfs.values.forEach(File::delete) // Also when the memory ran out.
        }
    }

    /** Merges [pending] into what is here, in one step. Then it merges its settings. */
    suspend fun restore(pending: PendingRestore): BackupSummary = withContext(Dispatchers.IO) {
        val content = pending.content
        try {
            // PDFs and rows together, under the lock of the store. A clean-up cannot come between and remove a PDF.
            storeLock.withLock {
                val wanted = notInDrive(content)
                pending.pdfs.forEach { (md5, copy) -> if (md5 in wanted) store.keep(copy, md5) else copy.delete() }
                MarkWrites.flush()
                db.withTransaction { merge(content, pending.strokes, here = wanted.filterTo(HashSet(), store::has)) }
            }
        } finally {
            pending.pdfs.values.forEach(File::delete) // What was kept is in the store now. The rest goes.
        }
        restoreSettings(content.settings)
        pending.summary
    }

    /** I did not restore it, so its copies go. */
    fun discard(pending: PendingRestore) {
        pending.pdfs.values.forEach(File::delete)
    }

    private fun readZip(input: InputStream, pdfs: MutableMap<String, File>): PendingRestore {
        var content: BackupContent? = null
        var strokes: List<AnnotationStroke> = emptyList()
        ZipInputStream(input.buffered()).use { zip ->
            var entries = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > MAX_ENTRIES) throw BackupRejected(BackupProblem.NotABackup, "Too many entries")
                val md5 = BACKUP_PDF.matchEntire(entry.name)?.groupValues?.get(1)
                when {
                    // First in the file. A backup from a newer Volti is refused here, before its PDFs are copied.
                    entry.name == BACKUP_JSON -> content = decodeBackup(readText(zip))

                    entry.name == BACKUP_STROKES -> strokes = readStrokes(zip)

                    md5 != null && md5 !in pdfs -> pdfs[md5] = receive(zip, md5)
                }
            }
        }
        val backup = content ?: throw BackupRejected(BackupProblem.NotABackup, "No $BACKUP_JSON")
        backup.check()
        return PendingRestore(backup, strokes, pdfs.toMap())
    }

    private suspend fun snapshot(): Pair<BackupContent, List<AnnotationStroke>> {
        val dao = db.backups()
        val settings = prefs.data.first()
        return db.withTransaction {
            val pieces = dao.entries().groupBy { it.setlistId }
            val content = BackupContent(
                format = BACKUP_FORMAT,
                made = System.currentTimeMillis(),
                ensembles = dao.ensembles().map {
                    BackupEnsemble(
                        it.id,
                        it.name,
                        it.instrument,
                        it.folderId,
                        it.resourceKey,
                        it.lookedAt,
                        it.shownColor.name,
                    )
                },
                files = dao.files().map { it.toBackup() },
                names = dao.names().map { n ->
                    val p = n.parts
                    BackupName(n.fileKey, n.name, p?.title, p?.composer, p?.arranger, p?.instrument)
                },
                symbols = dao.symbols().map {
                    BackupSymbol(
                        it.id,
                        it.scoreKey,
                        it.page,
                        it.symbol,
                        it.x,
                        it.y,
                        it.color,
                        it.text,
                    )
                },
                jumps = dao.jumps().map {
                    BackupJump(it.id, it.scoreKey, it.fromPage, it.fromX, it.fromY, it.toPage, it.toX, it.toY, it.color)
                },
                splits = dao.splits().map { BackupSplit(it.scoreKey, it.page, it.top, it.y) },
                lines = dao.lines().map { BackupLines(it.scoreKey, it.version, it.page, it.borders) },
                setlists = dao.setlists().map { setlist ->
                    BackupSetlist(
                        setlist.name,
                        setlist.createdAt,
                        setlist.ensembleId,
                        pieces[setlist.id].orEmpty().map {
                            BackupPiece(it.ensembleId, it.fileId, it.name?.title, it.name?.composer, it.name?.arranger)
                        },
                    )
                },
                settings = settings.toBackup(),
            )
            content to dao.strokes()
        }
    }

    private fun Preferences.toBackup() = BackupSettings(
        this[CROP_MARGINS],
        this[HALF_PAGE_TURNS],
        this[PEN_COLOR],
        this[FORGOTTEN].orEmpty(),
        this[TWO_PAGES],
        this[NAME_FORMAT],
        this[NAME_STAMPS].orEmpty(),
        this[NAME_CORRECTIONS].orEmpty(),
        this[INVERTED],
        this[TOOLBAR_PLACE],
        this[TOOLBAR_TOOLS],
        this[PEN_COLORS],
        this[STAMPS],
        this[TAP_TURNS],
        this[WIFI_ONLY],
        this[TIME_AND_BATTERY],
    )

    /** The backup into the database. A part whose PDF Drive cannot give is accepted only with its PDF [here]. */
    private suspend fun merge(content: BackupContent, strokes: List<AnnotationStroke>, here: Set<String>) {
        val dao = db.backups()
        val before = dao.files()
        val ids = mergeEnsembles(content, before)
        // An imported part is in one ensemble. Never a second copy, because its deletion would delete the marks too.
        val importedIn = before.filter { it.imported }.associate { it.fileId to it.ensembleId }
        val old = before.associateBy { it.ensembleId to it.fileId }
        dao.upsertFiles(
            content.files.mapNotNull { file ->
                val id = ids[file.ensemble] ?: return@mapNotNull null
                if (file.imported && importedIn[file.fileId].let { it != null && it != id }) return@mapNotNull null
                file.merged(old[id to file.fileId], id, here)
            },
        )
        dao.upsertNames(
            content.names.map { n ->
                // Pieces without a title are not from my backups: the name alone, as from an older Volti.
                val parts = n.title?.takeIf { it.isNotBlank() }?.let {
                    NameParts(
                        it,
                        n.composer,
                        n.arranger,
                        n.instrument,
                    )
                }
                FileName(n.fileKey, n.name, parts)
            },
        )
        dao.ensembles().forEach { db.files().applyNames(it.id) } // A name belongs to the file, in every ensemble.
        dao.upsertStrokes(strokes)
        dao.upsertSymbols(
            content.symbols.map {
                AnnotationSymbol(
                    it.id,
                    it.scoreKey,
                    it.page,
                    it.symbol,
                    it.x,
                    it.y,
                    it.color,
                    it.text,
                )
            },
        )
        dao.upsertJumps(
            content.jumps.map {
                AnnotationJump(it.id, it.scoreKey, it.fromPage, it.fromX, it.fromY, it.toPage, it.toX, it.toY, it.color)
            },
        )
        dao.upsertSplits(content.splits.map { AnnotationSplit(it.scoreKey, it.page, it.top, it.y) })
        dao.upsertLines(
            content.lines.map { LineBorders(it.scoreKey, it.version, it.page, it.borders.joinToString(",")) },
        )
        mergeSetlists(content.setlists, ids)
    }

    /**
     * Each ensemble of the backup onto the one here that reads the same Drive folder. With only imported parts, onto
     * the one that holds them, else one with the same name, else added. Never two onto one. Its backup key to its id.
     */
    private suspend fun mergeEnsembles(content: BackupContent, files: List<EnsembleFile>): Map<Long, Long> {
        val dao = db.backups()
        val here = dao.ensembles().associateBy { it.id }
        val holding = files.filter { it.imported }.associate { it.fileId to it.ensembleId }
        val importsOf = content.files.filter { it.imported }.groupBy({ it.ensemble }, { it.fileId })
        val used = HashSet<Long>()
        return content.ensembles.associate { backup ->
            val same = if (backup.folderId != null) {
                here.values.firstOrNull { it.folderId == backup.folderId }
            } else {
                importsOf[backup.key].orEmpty().mapNotNull(holding::get).firstOrNull { it !in used }?.let(here::get)
                    ?: here.values.firstOrNull { it.folderId == null && it.name == backup.name && it.id !in used }
            }
            val id = if (same != null) {
                dao.update(
                    same.copy(
                        name = backup.name,
                        instrument = backup.instrument,
                        resourceKey = backup.resourceKey ?: same.resourceKey,
                        color = backup.color ?: same.color,
                    ),
                )
                same.id
            } else {
                dao.insert(
                    Ensemble(
                        name = backup.name,
                        instrument = backup.instrument,
                        folderId = backup.folderId,
                        resourceKey = backup.resourceKey,
                        lookedAt = backup.lookedAt,
                        color = backup.color,
                    ),
                )
            }
            used += id
            backup.key to id
        }
    }

    /**
     * A setlist with the same name, made at the same time, is the same setlist. Its pieces become those of the backup.
     * A piece of a removed ensemble stays and waits until its folder is added again. This applies here and from the
     * backup, where it gets [NO_ENSEMBLE] (shown as gone, restored by `relinkPieces`).
     */
    private suspend fun mergeSetlists(setlists: List<BackupSetlist>, ids: Map<Long, Long>) {
        val dao = db.backups()
        val here = dao.setlists()
        val ensembles = dao.ensembles().mapTo(HashSet()) { it.id }
        // Not a piece that is only a name: it has no ensemble, but it waits for nothing.
        val waiting = dao.entries().filter { it.ensembleId !in ensembles && it.name == null }.groupBy { it.setlistId }
        for (backup in setlists) {
            val id = here.firstOrNull { it.name == backup.name && it.createdAt == backup.createdAt }?.id
                ?: dao.insert(
                    Setlist(
                        ensembleId = backup.ensemble?.let(ids::get),
                        name = backup.name,
                        createdAt = backup.createdAt,
                    ),
                )
            val pieces = backup.pieces.map {
                val name = it.title?.let { title -> SharedPiece(title, it.composer, it.arranger) }
                SetlistEntry(id, ids[it.ensemble] ?: NO_ENSEMBLE, it.fileId, 0, name)
            }
            val inBackup = pieces.mapTo(HashSet()) { it.fileId }
            val kept = waiting[id].orEmpty().filter { it.fileId !in inBackup }
            dao.clearPieces(id)
            dao.insertPieces(
                (pieces + kept).distinctBy { it.ensembleId to it.fileId }.mapIndexed { i, entry ->
                    entry.copy(
                        position = i,
                    )
                },
            )
        }
    }

    /**
     * The switches and pen colour of the backup win. The words I told Volti to forget add to those forgotten here, and
     * what Rename learned adds to what it learned here.
     */
    private suspend fun restoreSettings(settings: BackupSettings) {
        prefs.edit { p ->
            settings.cropMargins?.let { p[CROP_MARGINS] = it }
            settings.halfPageTurns?.let { p[HALF_PAGE_TURNS] = it }
            settings.twoPages?.let { p[TWO_PAGES] = it }
            settings.inverted?.let { p[INVERTED] = it }
            settings.wifiOnly?.let { p[WIFI_ONLY] = it }
            settings.timeAndBattery?.let { p[TIME_AND_BATTERY] = it }
            restoreChoices(p, settings)
            // A format that this Volti does not know, from a newer one, leaves mine.
            settings.nameFormat?.takeIf { s -> NameFormat.entries.any { it.name == s } }?.let { p[NAME_FORMAT] = it }
            settings.penColor?.takeIf { PenColor.of(it) != null }?.let { p[PEN_COLOR] = it }
            if (settings.forgotten.isNotEmpty()) p[FORGOTTEN] = p[FORGOTTEN].orEmpty() + settings.forgotten
            if (settings.nameStamps.isNotEmpty()) p[NAME_STAMPS] = p[NAME_STAMPS].orEmpty() + settings.nameStamps
            if (settings.nameCorrections.isNotEmpty()) {
                // A correction from the backup replaces mine of the same text, as a new one does.
                val restored = settings.nameCorrections.mapNotNull(::correctionOf).toMap()
                p[NAME_CORRECTIONS] = withCorrections(p[NAME_CORRECTIONS].orEmpty(), restored)
            }
        }
    }

    /** The choices of the reader and the toolbar. A name that this Volti does not know, from a newer one, leaves mine. */
    private fun restoreChoices(p: MutablePreferences, settings: BackupSettings) {
        settings.tapTurns?.takeIf { TapTurns.of(it).name == it }?.let { p[TAP_TURNS] = it }
        settings.toolbarPlace?.takeIf { ToolbarPlace.of(it).name == it }?.let { p[TOOLBAR_PLACE] = it }
        // Read as this Volti reads them: a tool, a colour or a symbol that it does not know is left out.
        settings.toolbarTools?.let { p[TOOLBAR_TOOLS] = ToolbarTool.of(it).stored() }
        settings.penColors?.let { p[PEN_COLORS] = colorsOf(it).stored { c -> c.name } }
        settings.stamps?.let { p[STAMPS] = stampsOf(it).stored(::stampName) }
    }

    /** A PDF from the zip, copied as an import is. Its md5 must be the one that its name gives. */
    private fun receive(zip: InputStream, md5: String): File {
        val (copy, got) = try {
            store.receive(zip)
        } catch (e: DownloadRejected) {
            val problem = if (e.reason == Rejection.NoSpace) BackupProblem.NoSpace else BackupProblem.NotABackup
            throw BackupRejected(problem, "Can't take in a PDF", e)
        }
        if (got != md5) {
            copy.delete()
            throw BackupRejected(BackupProblem.NotABackup, "A PDF's checksum doesn't match its name")
        }
        return copy
    }

    /** The JSON, at most [MAX_JSON_BYTES]. Volti refuses a file made to fill the memory. */
    private fun readText(zip: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(READ_BUFFER)
        while (true) {
            val n = zip.read(buffer)
            if (n < 0) break
            if (out.size() + n > MAX_JSON_BYTES) throw BackupRejected(BackupProblem.NotABackup, "Too large")
            out.write(buffer, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private companion object {
        /** The JSON, the strokes and the PDFs. */
        const val MAX_ENTRIES = 10_000

        /** Everything but the strokes: names, parts, setlists. Mine are a few hundred kB. This leaves room to parse. */
        const val MAX_JSON_BYTES = 16 * 1024 * 1024
        const val READ_BUFFER = 64 * 1024

        /** No ensemble id is 0. A piece with it waits for its ensemble, as a piece of a removed ensemble does. */
        const val NO_ENSEMBLE = 0L
    }
}

/** [pdf] opened, or null when it is gone. A PDF that is still there but cannot be read stops the backup. */
private fun opened(pdf: File): InputStream? = try {
    pdf.inputStream()
} catch (e: FileNotFoundException) {
    if (pdf.exists()) throw e
    Diagnostics.w("Can't back up a PDF that went during the backup", e)
    null
}

private fun summary(content: BackupContent, strokes: Int) =
    BackupSummary(content.ensembles.size, strokes + content.symbols.size + content.jumps.size, content.setlists.size)

/** The PDFs Drive cannot give again, so they go into the backup: those of imported parts and parts gone from Drive. */
private fun notInDrive(content: BackupContent): Set<String> =
    content.files.mapNotNullTo(LinkedHashSet()) { if (it.imported) it.md5 else it.localMd5 }

/** The version of an imported part is the one on the tablet. A part gone from Drive takes the version I kept. */
private fun EnsembleFile.toBackup() = BackupFile(
    ensembleId, fileId, resourceKey, name, folders,
    md5 = if (imported) localMd5 ?: md5 else md5,
    size, seenMd5, removed, addedAt, mine, decided, imported, displayName,
    localMd5 = localMd5.takeIf { removed && !imported },
)

/**
 * This part after the restore, from [old] (null: not here yet), in ensemble [ensembleId]. What I decided comes from
 * the backup, and what the tablet has stays. A PDF that Drive cannot give comes too when it is [here]. Volti does not
 * accept an imported part without one, because I could not play it.
 */
private fun BackupFile.merged(old: EnsembleFile?, ensembleId: Long, here: Set<String>): EnsembleFile? {
    val row = when {
        // Here already. The version on the tablet stays, also when it is newer than the one in the backup.
        imported -> old ?: toRow(ensembleId).copy(localMd5 = md5).takeIf { md5 in here }

        else -> (
            old ?: toRow(
                ensembleId,
            )
            ).let { if (it.localMd5 == null && localMd5 in here) it.copy(localMd5 = localMd5) else it }
    }
    return row?.copy(mine = mine, decided = decided, displayName = displayName)
}

/** A part that is not here yet. Volti downloads a Drive part when it is necessary. */
private fun BackupFile.toRow(ensembleId: Long) = EnsembleFile(
    ensembleId, fileId, resourceKey, name, folders, md5, size,
    seenMd5 = seenMd5,
    removed = removed,
    addedAt = addedAt,
    imported = imported,
)
