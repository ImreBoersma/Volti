package nl.imreboersma.volti.backup

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nl.imreboersma.volti.annotate.TEXT_MARK
import nl.imreboersma.volti.drive.isDriveId
import nl.imreboersma.volti.setlist.TITLE_PREFIX

/**
 * The format of the [BACKUP_JSON] of a backup. It goes one higher with every change that an older Volti cannot read.
 * Volti reads an older file as it is. It refuses a newer file whole, and never reads half of it. 2: jumps (2026-12-03),
 * which a Volti of format 1 would ignore without a word. 3: where the line of a half turn falls on each page
 * (2026-12-03), the same. 4: texts on the page (2026-12-08), which a Volti of format 3 would keep as a mark without its
 * text. 5: a setlist piece that is only a name (2026-12-22), which a Volti of format 4 would keep without its name. 6: the
 * borders between lines that I corrected (2026-12-30), which a Volti of format 5 would ignore.
 */
const val BACKUP_FORMAT = 6

/** In the .volti zip: everything I made, as JSON. */
const val BACKUP_JSON = "backup.json"

/** In the .volti zip: the pen strokes, androidx.ink's bytes as they are (see [writeStrokes]). */
const val BACKUP_STROKES = "strokes.bin"

/** In the .volti zip: a PDF that is not in Drive, by its md5. Volti never writes a file by a name from the zip. */
val BACKUP_PDF = Regex("""pdfs/([0-9a-f]{32})\.pdf""")

/** The name of a version, as the PDF store names files. Volti refuses a backup with any other name. */
private val MD5 = Regex("[0-9a-f]{32}")

/**
 * Everything I made except the strokes, which go next to it in [BACKUP_STROKES]. This file refers to ensembles by
 * [BackupEnsemble.key], its own key.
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
    val lines: List<BackupLines> = emptyList(),
    val settings: BackupSettings = BackupSettings(),
)

/** An ensemble. [color] is the colour it shows, so it looks the same after a restore that gives it a different id. */
@Serializable
data class BackupEnsemble(
    val key: Long,
    val name: String,
    val instrument: String,
    val folderId: String? = null,
    val resourceKey: String? = null,
    val lookedAt: Long? = null,
    @SerialName("colour") val color: String? = null, // Stored with its old name.
)

/**
 * A part and what I decided about it. The zip holds the PDF of an imported part, under its [md5]. It also holds a part
 * that I kept after it went from Drive, under [localMd5], because Drive cannot give it again.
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

/** My name for a file, and its pieces from Rename (#126). An older Volti leaves the pieces out. */
@Serializable
data class BackupName(
    val fileKey: String,
    val name: String,
    val title: String? = null,
    val composer: String? = null,
    val arranger: String? = null,
    val instrument: String? = null,
)

@Serializable
data class BackupSymbol(
    val id: String,
    val scoreKey: String,
    val page: Int,
    val symbol: String,
    val x: Float,
    val y: Float,
    val color: Int,
    val text: String? = null,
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

/** Where I put the borders between the lines of [page] of one [version] of a file (its md5), 0 to 1 down it. */
@Serializable
data class BackupLines(val scoreKey: String, val version: String, val page: Int, val borders: List<Float>)

/** A setlist and its pieces, in order. */
@Serializable
data class BackupSetlist(
    val name: String,
    val createdAt: Long,
    val ensemble: Long? = null,
    val pieces: List<BackupPiece> = emptyList(),
)

/** A part of a setlist, or ([title] not null) a piece that is only a name, from a shared setlist. */
@Serializable
data class BackupPiece(
    val ensemble: Long,
    val fileId: String,
    val title: String? = null,
    val composer: String? = null,
    val arranger: String? = null,
)

/**
 * The settings that are mine to keep: the switches of the reader, the last pen colour, the words I told Volti to
 * forget, the format of the names of parts.
 */
@Serializable
data class BackupSettings(
    val cropMargins: Boolean? = null,
    val halfPageTurns: Boolean? = null,
    val penColor: Int? = null,
    val forgotten: Set<String> = emptySet(),
    val twoPages: Boolean? = null,
    val nameFormat: String? = null,
    /** What Rename learned from my names for scans (#114, #115), as DataStore keeps it. An older Volti leaves it out. */
    val nameStamps: Set<String> = emptySet(),
    val nameCorrections: Set<String> = emptySet(),
    /** The score in cream on black (#117). An older Volti leaves it out. */
    val inverted: Boolean? = null,
    /** Where the annotation toolbar is (#118). An older Volti leaves it out. */
    val toolbarPlace: String? = null,
    /** The tools of the toolbar, as ReaderSettings stores them (#119). An older Volti leaves it out. */
    val toolbarTools: String? = null,
    /** The pen colours that the toolbar shows, in my order (#120). An older Volti leaves it out. */
    val penColors: String? = null,
    /** The symbols that the toolbar shows, in my order (#120). An older Volti leaves it out. */
    val stamps: String? = null,
    /** Where a tap turns the page (#121). An older Volti leaves it out. */
    val tapTurns: String? = null,
    /** Downloads only on Wi-Fi (#122). An older Volti leaves it out. */
    val wifiOnly: Boolean? = null,
    /** The time and the battery at the top of the reader (#107). An older Volti leaves it out. */
    val timeAndBattery: Boolean? = null,
)

/** Why Volti cannot restore a file or write a backup. */
enum class BackupProblem { NotABackup, Newer, NoSpace, TooLarge }

class BackupRejected(val problem: BackupProblem, message: String, cause: Throwable? = null) : Exception(message, cause)

private val json = Json { ignoreUnknownKeys = true }

fun encodeBackup(content: BackupContent): String = json.encodeToString(content)

/** [text] as a backup. It reads the format first, so that it refuses a newer one before it reads anything else. */
fun decodeBackup(text: String): BackupContent {
    val format = formatOf(text)
    if (format > BACKUP_FORMAT) throw BackupRejected(BackupProblem.Newer, "Format $format")
    return try {
        json.decodeFromString<BackupContent>(text)
    } catch (e: IllegalArgumentException) { // Serialization's own exceptions are among these.
        throw BackupRejected(BackupProblem.NotABackup, "Not a backup", e)
    }
}

/** Reads only the format and does not keep the rest. Volti refuses a newer file before it parses the content. */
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

/** The longest text that a backup can hold in one field: names, ids, folders. A longer text is not from my backups. */
private const val MAX_TEXT = 4096
private const val MAX_FOLDERS = 64

/** The most borders on one page: far more lines than a page of music has. */
private const val MAX_BORDERS = 128

/**
 * Every field is within bounds before Volti writes anything. Md5s name files, so they must look like one. Texts and
 * lists stay short enough for a database row. A Drive folder is one ensemble. Volti restores nothing from a file that
 * fails.
 */
internal fun BackupContent.check() {
    val ok = files.all { it.fits() } &&
        ensembles.all { text(it.name, it.instrument, it.color) && driveIds(it.folderId, it.resourceKey) } &&
        ensembles.mapNotNull { it.folderId }.let { it.size == it.toSet().size } &&
        ensembles.map { it.key }.let { it.size == it.toSet().size } &&
        names.all { text(it.fileKey, it.name, it.title, it.composer, it.arranger, it.instrument) } &&
        marksFit() &&
        lines.all { it.fits() } &&
        setlists.all { s -> text(s.name) && s.pieces.all { it.fits() } } &&
        (settings.forgotten + settings.nameStamps + settings.nameCorrections).all { text(it) }
    if (!ok) throw BackupRejected(BackupProblem.NotABackup, "A field out of bounds")
}

private fun BackupLines.fits() = text(scoreKey) && MD5.matches(version) && page >= 0 &&
    borders.size <= MAX_BORDERS && borders.all { it in 0f..1f } && borders.zipWithNext().all { (a, b) -> a < b }

/** A name only on a piece that is only a name: a real part with a name would say that I have no part for it. */
private fun BackupPiece.fits() =
    text(fileId, title, composer, arranger) && (title == null || fileId.startsWith(TITLE_PREFIX))

private fun BackupContent.marksFit() = symbols.all {
    text(
        it.id,
        it.scoreKey,
        it.symbol,
        it.text,
    ) && it.hasItsText()
} &&
    jumps.all { text(it.id, it.scoreKey) && it.fromPage >= 0 && it.toPage >= 0 } &&
    splits.all { text(it.scoreKey) && it.page >= 0 && it.top >= 0 && it.y in 0f..1f }

/** A text with nothing in it would be a mark that I cannot see, nor rub out. */
private fun BackupSymbol.hasItsText() = symbol != TEXT_MARK || !text.isNullOrBlank()

private fun BackupFile.fits() = listOfNotNull(md5, seenMd5, localMd5).all(MD5::matches) &&
    text(fileId, name, displayName) &&
    (imported || driveIds(fileId, resourceKey)) &&
    folders.size <= MAX_FOLDERS &&
    folders.all { text(it) }

/** Ids that go to Drive, in its query and headers, use only the characters of Drive. */
private fun driveIds(vararg values: String?) = values.all { it == null || isDriveId(it) }

private fun text(vararg values: String?) = values.all { it == null || it.length <= MAX_TEXT }
