package nl.imreboersma.volti.setlist

import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.nameParts

/**
 * The format of a shared setlist. It goes one higher with every change that an older Volti cannot read. A backup is
 * also a .volti file, but a zip: a shared setlist is JSON, so the two are not the same when Volti opens one.
 */
const val SHARED_SETLIST_FORMAT = 1

/** In every shared setlist, so Volti does not take some other JSON for one. */
const val SHARED_SETLIST_KIND = "volti-setlist"

/** JSON, so a mail or chat app sends it as it is. [SharedFileProvider] says it too. */
const val SHARED_SETLIST_TYPE = "application/json"

/**
 * A setlist that I share with another player (#136): its name and, in order, the names of its pieces. No PDFs and no
 * file names: the other player finds the pieces in their own parts.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SharedSetlist(
    val format: Int,
    val name: String,
    val pieces: List<SharedPiece>,
    // Written also when it is the default, so that the file always says what it is.
    @EncodeDefault val kind: String = SHARED_SETLIST_KIND,
)

/** A piece by its name, as my list shows it. Volti keeps an artist as the composer. */
@Serializable
data class SharedPiece(val title: String, val composer: String? = null, val arranger: String? = null)

private val json = Json { ignoreUnknownKeys = true }

fun encodeSharedSetlist(setlist: SharedSetlist): String = json.encodeToString(setlist)

fun decodeSharedSetlist(text: String): SharedSetlist = json.decodeFromString(text)

/** [pieces] by my names for them. A piece whose file is gone from its ensemble has no name, so it is not shared. */
fun sharedSetlist(name: String, pieces: List<SetlistPiece>, format: NameFormat) = SharedSetlist(
    SHARED_SETLIST_FORMAT,
    name,
    pieces.mapNotNull { it.file?.nameParts(format) }.map { SharedPiece(it.title, it.composer, it.arranger) },
)

/** The message with the file, for a player who reads it before they open it: the name, then a numbered list. */
fun SharedSetlist.message(): String =
    (listOf("$name:") + pieces.mapIndexed { i, piece -> "${i + 1}. ${piece.title}" }).joinToString("\n")

/**
 * The file's name: the setlist's name, without the characters that a file name cannot have. Not longer than a file
 * system takes, and never only ".volti", which some apps do not show.
 */
fun SharedSetlist.fileName(): String =
    name.replace(Regex("""[/\\:*?"<>|\x00-\x1f]"""), "_").take(MAX_FILE_NAME).trim().ifEmpty { "setlist" } + ".volti"

/** Characters, not bytes: 60 characters of at most 4 bytes, and ".volti", are under the 255 bytes of a file name. */
private const val MAX_FILE_NAME = 60

/**
 * Gives the shared setlist to the app that I share it with. It says that the file is JSON: from the name alone, the
 * other app would get "some file", and a chat app would not send it back as JSON.
 */
class SharedFileProvider : FileProvider() {
    override fun getType(uri: Uri): String = SHARED_SETLIST_TYPE // It has nothing else (shared_paths.xml).
}
