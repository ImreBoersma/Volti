package nl.imreboersma.volti.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nl.imreboersma.volti.drive.isDriveId

/**
 * The format of a backup's [BACKUP_JSON]: one higher with every change an older Volti can't read. An older file is
 * read as it is; a newer one is refused whole, never half read. 2: jumps (2026-12-03), which a Volti of format 1
 * would leave out without a word. 3: where the line of a half turn falls per page (2026-12-03), the same.
 */
const val BACKUP_FORMAT = 3

/** In the .volti zip: everything I made, as JSON. */
const val BACKUP_JSON = "backup.json"

/** In the .volti zip: the pen strokes, androidx.ink's bytes as they are (see [writeStrokes]). */
const val BACKUP_STROKES = "strokes.bin"

/** In the .volti zip: a PDF that isn't in Drive, by its md5. Nothing is ever written by a name from the zip. */
val BACKUP_PDF = Regex("""pdfs/([0-9a-f]{32})\.pdf""")

/** A version's name, as the PDF store names files: anything else in a backup refuses it. */
private val MD5 = Regex("[0-9a-f]{32}")

/**
 * Everything I made but the strokes, which go beside it in [BACKUP_STROKES]. Ensembles are referred to by
 * [BackupEnsemble.key], this file's own.
 */
@Serializable
data class BackupContent(
    val format: Int,
    val made: Long,
    val ensembles: List<BackupEnsemble> = emptyList(),
    val files: List<BackupFile> = emptyList(),
    val names: List<BackupName> = emptyList(),
    val symbols: List<BackupSymbol> = emptyList(),
    val jumps: List<BackupJump> = emptyList(),
    val splits: List<BackupSplit> = emptyList(),
    val setlists: List<BackupSetlist> = emptyList(),
    val settings: BackupSettings = BackupSettings(),
)

/** An ensemble; [colour] is the one it shows, so it looks the same after a restore that gives it another id. */
@Serializable
data class BackupEnsemble(
    val key: Long,
    val name: String,
    val instrument: String,
    val folderId: String? = null,
    val resourceKey: String? = null,
    val lookedAt: Long? = null,
    val colour: String? = null,
)

/**
 * A part and what I decided about it. An imported one's PDF is in the zip, under its [md5]; so is one gone from Drive
 * that I kept, under [localMd5]: Drive can't give it again.
 */
@Serializable
data class BackupFile(
    val ensemble: Long,
    val fileId: String,
    val resourceKey: String? = null,
    val name: String,
    val folders: List<String> = emptyList(),
    val md5: String,
    val size: Long,
    val seenMd5: String? = null,
    val removed: Boolean = false,
    val addedAt: Long? = null,
    val mine: Boolean = false,
    val decided: Boolean = false,
    val imported: Boolean = false,
    val displayName: String? = null,
    val localMd5: String? = null,
)

@Serializable
data class BackupName(val fileKey: String, val name: String)

@Serializable
data class BackupSymbol(
    val id: String,
    val scoreKey: String,
    val page: Int,
    val symbol: String,
    val x: Float,
    val y: Float,
    val color: Int,
)

/** A jump I set: from a page to a page, both ends where I placed them. */
@Serializable
data class BackupJump(
    val id: String,
    val scoreKey: String,
    val fromPage: Int,
    val fromX: Float,
    val fromY: Float,
    val toPage: Int,
    val toX: Float,
    val toY: Float,
    val color: Int,
)

/** Where I dragged the line of a half turn from [page], [top] above it: [y] down [page], 0 to 1. */
@Serializable
data class BackupSplit(val scoreKey: String, val page: Int, val top: Int, val y: Float)

/** A setlist and its pieces, in order. */
@Serializable
data class BackupSetlist(
    val name: String,
    val createdAt: Long,
    val ensemble: Long? = null,
    val pieces: List<BackupPiece> = emptyList(),
)

@Serializable
data class BackupPiece(val ensemble: Long, val fileId: String)

/** The settings that are mine to keep: the reading switches, the last pen colour, the words I told Volti to forget. */
@Serializable
data class BackupSettings(
    val cropMargins: Boolean? = null,
    val halfPageTurns: Boolean? = null,
    val penColor: Int? = null,
    val forgotten: Set<String> = emptySet(),
)

/** Why a file can't be restored, or a backup can't be written. */
enum class BackupProblem { NotABackup, Newer, NoSpace, TooLarge }

class BackupRejected(val problem: BackupProblem, message: String, cause: Throwable? = null) : Exception(message, cause)

private val json = Json { ignoreUnknownKeys = true }

fun encodeBackup(content: BackupContent): String = json.encodeToString(content)

/** [text] as a backup: its format first, so a newer one is refused before anything else is read. */
fun decodeBackup(text: String): BackupContent {
    val format = formatOf(text)
    if (format > BACKUP_FORMAT) throw BackupRejected(BackupProblem.Newer, "Format $format")
    return try {
        json.decodeFromString<BackupContent>(text)
    } catch (e: IllegalArgumentException) { // Serialization's own exceptions are among these.
        throw BackupRejected(BackupProblem.NotABackup, "Not a backup", e)
    }
}

/** Only the format, read without keeping the rest: a newer file is refused before its content is parsed. */
@Serializable
private data class FormatOnly(val format: Int? = null)

private fun formatOf(text: String): Int {
    val format = try {
        json.decodeFromString<FormatOnly>(text).format
    } catch (e: IllegalArgumentException) {
        throw BackupRejected(BackupProblem.NotABackup, "Not JSON", e)
    }
    return format ?: throw BackupRejected(BackupProblem.NotABackup, "No format")
}

/** The longest text a backup may hold in one field: names, ids, folders. Longer, and it isn't one of mine. */
private const val MAX_TEXT = 4096
private const val MAX_FOLDERS = 64

/**
 * Every field within bounds before anything is written: md5s name files, so they must look like one; texts and lists
 * stay short enough for a database row; a Drive folder is one ensemble. A file that fails isn't restored at all.
 */
internal fun BackupContent.check() {
    val ok = files.all { it.fits() } &&
        ensembles.all { text(it.name, it.instrument, it.colour) && driveIds(it.folderId, it.resourceKey) } &&
        ensembles.mapNotNull { it.folderId }.let { it.size == it.toSet().size } &&
        ensembles.map { it.key }.let { it.size == it.toSet().size } &&
        names.all { text(it.fileKey, it.name) } &&
        marksFit() &&
        setlists.all { s -> text(s.name) && s.pieces.all { text(it.fileId) } } &&
        settings.forgotten.all { text(it) }
    if (!ok) throw BackupRejected(BackupProblem.NotABackup, "A field out of bounds")
}

private fun BackupContent.marksFit() = symbols.all { text(it.id, it.scoreKey, it.symbol) } &&
    jumps.all { text(it.id, it.scoreKey) && it.fromPage >= 0 && it.toPage >= 0 } &&
    splits.all { text(it.scoreKey) && it.page >= 0 && it.top >= 0 && it.y in 0f..1f }

private fun BackupFile.fits() = listOfNotNull(md5, seenMd5, localMd5).all(MD5::matches) &&
    text(fileId, name, displayName) &&
    (imported || driveIds(fileId, resourceKey)) &&
    folders.size <= MAX_FOLDERS &&
    folders.all { text(it) }

/** Ids that go to Drive, in its query and headers: only Drive's own characters. */
private fun driveIds(vararg values: String?) = values.all { it == null || isDriveId(it) }

private fun text(vararg values: String?) = values.all { it == null || it.length <= MAX_TEXT }
