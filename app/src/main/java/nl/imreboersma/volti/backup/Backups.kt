package nl.imreboersma.volti.backup

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.imreboersma.volti.annotate.AnnotationJump
import nl.imreboersma.volti.annotate.AnnotationSplit
import nl.imreboersma.volti.annotate.AnnotationStroke
import nl.imreboersma.volti.annotate.AnnotationSymbol
import nl.imreboersma.volti.annotate.MarkWrites
import nl.imreboersma.volti.annotate.PEN_COLOR
import nl.imreboersma.volti.annotate.PenColor
import nl.imreboersma.volti.data.CROP_MARGINS
import nl.imreboersma.volti.data.FORGOTTEN
import nl.imreboersma.volti.data.HALF_PAGE_TURNS
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.FileName
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.shownColour
import nl.imreboersma.volti.drive.DownloadRejected
import nl.imreboersma.volti.drive.PdfStore
import nl.imreboersma.volti.drive.Rejection
import nl.imreboersma.volti.setlist.Setlist
import nl.imreboersma.volti.setlist.SetlistEntry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What a backup holds, counted: said before a restore, and after a backup or a restore. */
data class BackupSummary(val ensembles: Int, val marks: Int, val setlists: Int)

/** A backup read and checked, its PDFs copied in beside the store, until I say Restore or not. */
class PendingRestore internal constructor(
    internal val content: BackupContent,
    internal val strokes: List<AnnotationStroke>,
    internal val pdfs: Map<String, File>,
) {
    val summary get() = summary(content, strokes.size)
}

/**
 * Backs up everything I made into one .volti file, and restores one by merging it into what is here: where both have
 * the same thing, the backup's wins. A backup file is untrusted input, like a PDF: read within limits, every field
 * checked, every PDF in it checked as an import is, and nothing written by a name it gives.
 */
class Backups(
    private val db: VoltiDatabase,
    private val store: PdfStore,
    private val storeLock: Mutex,
    private val prefs: DataStore<Preferences>,
) {
    /** Writes the backup to what [open] opens, once everything is read: a failure before leaves the file alone. */
    suspend fun write(open: () -> OutputStream): BackupSummary = withContext(Dispatchers.IO) {
        MarkWrites.flush() // A mark made just now is in it.
        val (content, strokes) = snapshot()
        val text = encodeBackup(content).encodeToByteArray()
        val pdfs = notInDrive(content).associateWith(store::fileFor).filterValues(File::isFile)
        // A backup that Restore would refuse is worse than none: I'd find out on the day I need it.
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
                // Swept away by a clean-up since: its part is gone, and the rest is still backed up.
                val input = opened(pdf) ?: continue
                zip.putNextEntry(ZipEntry("pdfs/$md5.pdf"))
                input.use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        summary(content, strokes.size)
    }

    /** Reads and checks the backup in [input]; nothing changes here until [restore]. */
    suspend fun read(input: InputStream): PendingRestore = withContext(Dispatchers.IO) {
        val pdfs = mutableMapOf<String, File>()
        var read = false
        try {
            readZip(input, pdfs).also { read = true }
        } catch (e: ZipException) {
            throw BackupRejected(BackupProblem.NotABackup, "Not a zip", e)
        } catch (e: IllegalArgumentException) { // A zip entry's name that isn't text, among others.
            throw BackupRejected(BackupProblem.NotABackup, "Can't read the zip", e)
        } finally {
            if (!read) pdfs.values.forEach(File::delete) // Also when the memory ran out.
        }
    }

    /** Merges [pending] into what is here, in one go; then its settings. */
    suspend fun restore(pending: PendingRestore): BackupSummary = withContext(Dispatchers.IO) {
        val content = pending.content
        try {
            // Under the store's lock, PDFs and rows together: a clean-up can't come between and sweep a PDF away.
            storeLock.withLock {
                val wanted = notInDrive(content)
                pending.pdfs.forEach { (md5, copy) -> if (md5 in wanted) store.keep(copy, md5) else copy.delete() }
                MarkWrites.flush()
                db.withTransaction { merge(content, pending.strokes, here = wanted.filterTo(HashSet(), store::has)) }
            }
        } finally {
            pending.pdfs.values.forEach(File::delete) // What was kept is in the store by now; the rest goes.
        }
        restoreSettings(content.settings)
        pending.summary
    }

    /** I didn't restore it: its copies go. */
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
                    // First in the file: one from a newer Volti is refused here, before its PDFs are copied in.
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
                        it.shownColour.name,
                    )
                },
                files = dao.files().map { it.toBackup() },
                names = dao.names().map { BackupName(it.fileKey, it.name) },
                symbols = dao.symbols().map {
                    BackupSymbol(
                        it.id,
                        it.scoreKey,
                        it.page,
                        it.symbol,
                        it.x,
                        it.y,
                        it.color,
                    )
                },
                jumps = dao.jumps().map {
                    BackupJump(it.id, it.scoreKey, it.fromPage, it.fromX, it.fromY, it.toPage, it.toX, it.toY, it.color)
                },
                splits = dao.splits().map { BackupSplit(it.scoreKey, it.page, it.top, it.y) },
                setlists = dao.setlists().map { setlist ->
                    BackupSetlist(
                        setlist.name,
                        setlist.createdAt,
                        setlist.ensembleId,
                        pieces[setlist.id].orEmpty().map { BackupPiece(it.ensembleId, it.fileId) },
                    )
                },
                settings = BackupSettings(
                    settings[CROP_MARGINS],
                    settings[HALF_PAGE_TURNS],
                    settings[PEN_COLOR],
                    settings[FORGOTTEN].orEmpty(),
                ),
            )
            content to dao.strokes()
        }
    }

    /** The backup into the database; a part whose PDF Drive can't give is taken in only with its PDF [here]. */
    private suspend fun merge(content: BackupContent, strokes: List<AnnotationStroke>, here: Set<String>) {
        val dao = db.backups()
        val before = dao.files()
        val ids = mergeEnsembles(content, before)
        // An imported part is in one ensemble: never a second copy, whose deletion would take the marks with it.
        val importedIn = before.filter { it.imported }.associate { it.fileId to it.ensembleId }
        val old = before.associateBy { it.ensembleId to it.fileId }
        dao.upsertFiles(
            content.files.mapNotNull { file ->
                val id = ids[file.ensemble] ?: return@mapNotNull null
                if (file.imported && importedIn[file.fileId].let { it != null && it != id }) return@mapNotNull null
                file.merged(old[id to file.fileId], id, here)
            },
        )
        dao.upsertNames(content.names.map { FileName(it.fileKey, it.name) })
        dao.ensembles().forEach { db.files().applyNames(it.id) } // A name is the file's, in every ensemble.
        dao.upsertStrokes(strokes)
        dao.upsertSymbols(
            content.symbols.map { AnnotationSymbol(it.id, it.scoreKey, it.page, it.symbol, it.x, it.y, it.color) },
        )
        dao.upsertJumps(
            content.jumps.map {
                AnnotationJump(it.id, it.scoreKey, it.fromPage, it.fromX, it.fromY, it.toPage, it.toX, it.toY, it.color)
            },
        )
        dao.upsertSplits(content.splits.map { AnnotationSplit(it.scoreKey, it.page, it.top, it.y) })
        mergeSetlists(content.setlists, ids)
    }

    /**
     * Each of the backup's ensembles onto the one here that reads the same Drive folder; with only imported parts, the
     * one that holds them, else one of the same name; else added. Never two onto one. Its key in the backup to its id.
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
                        colour = backup.colour ?: same.colour,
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
                        colour = backup.colour,
                    ),
                )
            }
            used += id
            backup.key to id
        }
    }

    /**
     * A setlist is the same one with the same name, made at the same time: its pieces become the backup's. A piece of
     * a removed ensemble stays, waiting for its folder to be added again: here, and from the backup, where it gets
     * [NO_ENSEMBLE] (shown as gone, taken back by `relinkPieces`).
     */
    private suspend fun mergeSetlists(setlists: List<BackupSetlist>, ids: Map<Long, Long>) {
        val dao = db.backups()
        val here = dao.setlists()
        val ensembles = dao.ensembles().mapTo(HashSet()) { it.id }
        val waiting = dao.entries().filter { it.ensembleId !in ensembles }.groupBy { it.setlistId }
        for (backup in setlists) {
            val id = here.firstOrNull { it.name == backup.name && it.createdAt == backup.createdAt }?.id
                ?: dao.insert(
                    Setlist(
                        ensembleId = backup.ensemble?.let(ids::get),
                        name = backup.name,
                        createdAt = backup.createdAt,
                    ),
                )
            val pieces = backup.pieces.map { (ids[it.ensemble] ?: NO_ENSEMBLE) to it.fileId }
            val inBackup = pieces.mapTo(HashSet()) { it.second }
            val kept = waiting[id].orEmpty().filter { it.fileId !in inBackup }.map { it.ensembleId to it.fileId }
            dao.clearPieces(id)
            dao.insertPieces((pieces + kept).distinct().mapIndexed { i, (e, f) -> SetlistEntry(id, e, f, i) })
        }
    }

    /** The backup's switches and pen colour win; the words I told Volti to forget add to those forgotten here. */
    private suspend fun restoreSettings(settings: BackupSettings) {
        prefs.edit { p ->
            settings.cropMargins?.let { p[CROP_MARGINS] = it }
            settings.halfPageTurns?.let { p[HALF_PAGE_TURNS] = it }
            settings.penColor?.takeIf { PenColor.of(it) != null }?.let { p[PEN_COLOR] = it }
            if (settings.forgotten.isNotEmpty()) p[FORGOTTEN] = p[FORGOTTEN].orEmpty() + settings.forgotten
        }
    }

    /** A PDF from the zip, copied in as an import is: its md5 must be the one its name says. */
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

    /** The JSON, at most [MAX_JSON_BYTES]: a file made to fill the memory is refused. */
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

        /** Everything but the strokes: names, parts, setlists. Mine are a few hundred kB; this leaves room to parse. */
        const val MAX_JSON_BYTES = 16 * 1024 * 1024
        const val READ_BUFFER = 64 * 1024

        /** No ensemble id is 0: a piece with it waits for its ensemble, as one of a removed ensemble does. */
        const val NO_ENSEMBLE = 0L
    }
}

/** [pdf] opened, or null when it is gone. One that is still there but can't be read breaks the backup off. */
private fun opened(pdf: File): InputStream? = try {
    pdf.inputStream()
} catch (e: FileNotFoundException) {
    if (pdf.exists()) throw e
    Log.w("Volti", "Can't back up a PDF that went during the backup", e)
    null
}

private fun summary(content: BackupContent, strokes: Int) =
    BackupSummary(content.ensembles.size, strokes + content.symbols.size + content.jumps.size, content.setlists.size)

/** The PDFs Drive can't give again, so they go into the backup: imported parts', and those of parts gone from Drive. */
private fun notInDrive(content: BackupContent): Set<String> =
    content.files.mapNotNullTo(LinkedHashSet()) { if (it.imported) it.md5 else it.localMd5 }

/** An imported part's version is the one on the tablet; a part gone from Drive takes the version I kept. */
private fun EnsembleFile.toBackup() = BackupFile(
    ensembleId, fileId, resourceKey, name, folders,
    md5 = if (imported) localMd5 ?: md5 else md5,
    size, seenMd5, removed, addedAt, mine, decided, imported, displayName,
    localMd5 = localMd5.takeIf { removed && !imported },
)

/**
 * This part after the restore, from [old] (null: not here yet), in ensemble [ensembleId]: what I decided comes from the
 * backup, what the tablet has stays. A PDF Drive can't give comes along when it is [here]; an imported part without
 * one isn't taken in, as it couldn't be played.
 */
private fun BackupFile.merged(old: EnsembleFile?, ensembleId: Long, here: Set<String>): EnsembleFile? {
    val row = when {
        // Here already: the version on the tablet stays, also when it is newer than the backup's.
        imported -> old ?: toRow(ensembleId).copy(localMd5 = md5).takeIf { md5 in here }

        else -> (
            old ?: toRow(
                ensembleId,
            )
            ).let { if (it.localMd5 == null && localMd5 in here) it.copy(localMd5 = localMd5) else it }
    }
    return row?.copy(mine = mine, decided = decided, displayName = displayName)
}

/** A part that isn't here yet: a Drive one is downloaded when it is wanted. */
private fun BackupFile.toRow(ensembleId: Long) = EnsembleFile(
    ensembleId, fileId, resourceKey, name, folders, md5, size,
    seenMd5 = seenMd5,
    removed = removed,
    addedAt = addedAt,
    imported = imported,
)
