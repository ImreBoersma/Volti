package nl.imreboersma.volti.data

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.buildChildDocumentsUriUsingTree
import android.provider.DocumentsContract.buildDocumentUriUsingTree
import android.provider.DocumentsContract.getTreeDocumentId
import nl.imreboersma.volti.Diagnostics
import java.text.Collator
import java.text.Normalizer

/** Something the library lists: a score to open, or a folder to go into. */
sealed interface LibraryEntry {
    val name: String
}

data class Score(val uri: Uri, override val name: String) : LibraryEntry

/** A folder inside the granted tree, by its document id. */
data class Subfolder(val documentId: String, override val name: String) : LibraryEntry

internal data class DocumentRow(val id: String, val name: String, val mimeType: String?)

private const val PDF = "application/pdf"

/**
 * Compares names as a person reads them: "Mars 2" before "Mars 10", and case and accents as the
 * locale sorts them. Runs of ASCII digits compare by value, other runs by [Collator], and a number
 * comes before text. The cut decides the kind of every chunk, never a second test. Thus a fullwidth
 * or Arabic-Indic digit is text, the order stays consistent and the sort cannot throw.
 */
internal class NaturalOrder(private val collator: Collator = Collator.getInstance()) : Comparator<String> {
    private val chunk = Regex("""[0-9]+|[^0-9]+""")

    override fun compare(a: String, b: String): Int {
        val left = chunk.findAll(a).map { it.value }.iterator()
        val right = chunk.findAll(b).map { it.value }.iterator()
        while (left.hasNext() && right.hasNext()) {
            val x = left.next()
            val y = right.next()
            val xNumber = x[0] in '0'..'9'
            val yNumber = y[0] in '0'..'9'
            val result = when {
                xNumber && yNumber -> compareNumbers(x, y)
                xNumber -> -1
                yNumber -> 1
                else -> collator.compare(x, y)
            }
            if (result != 0) return result
        }
        return left.hasNext().compareTo(right.hasNext())
    }

    /** By value, without a parse, so a 30-digit run cannot overflow. Leading zeros break ties ("07" after "7"). */
    private fun compareNumbers(x: String, y: String): Int {
        val a = x.trimStart('0')
        val b = y.trimStart('0')
        return compareValuesBy(a, b, { it.length }, { it }).takeIf { it != 0 } ?: x.length.compareTo(y.length)
    }
}

/** Folders first, then PDFs (by MIME type), each in natural order. Everything else is left out. */
internal fun libraryRows(rows: List<DocumentRow>): List<DocumentRow> {
    val order = NaturalOrder()
    val (folders, files) = rows.partition { it.mimeType == Document.MIME_TYPE_DIR }
    return folders.sortedWith(compareBy(order) { it.name }) +
        files.filter { it.mimeType == PDF }.sortedWith(compareBy(order) { it.name })
}

/** Reads columns by name. Skips rows without an id or a name, and does not fail the whole list. */
internal fun Cursor.toRows(): List<DocumentRow> {
    val id = getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
    val name = getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
    val mime = getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
    return buildList {
        while (moveToNext()) {
            val rowId = getString(id)
            val rowName = getString(name)
            if (rowId != null && rowName != null) add(DocumentRow(rowId, rowName, getString(mime)))
        }
    }
}

/**
 * Lists the subfolders and PDFs directly inside [folderId] (default: the top of [tree]) with one query,
 * not one per file. Returns null if the folder is gone, because then the provider returns no cursor. Throws
 * SecurityException if the grant is gone, or if [folderId] is not inside [tree]. The provider checks
 * that, so nothing outside the granted folder is reachable. Blocking: do not call it on the main thread.
 */
fun listFolder(resolver: ContentResolver, tree: Uri, folderId: String = getTreeDocumentId(tree)): List<LibraryEntry>? {
    val children = buildChildDocumentsUriUsingTree(tree, folderId)
    val projection = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
    val rows = resolver.query(children, projection, null, null, null)?.use { it.toRows() } ?: return null
    return libraryRows(rows).map { row ->
        if (row.mimeType == Document.MIME_TYPE_DIR) {
            Subfolder(row.id, row.name)
        } else {
            Score(buildDocumentUriUsingTree(tree, row.id), row.name)
        }
    }
}

/** The display name of the top of [tree], as the user knows it ("Bladmuziek"). Null if Volti cannot read it. */
fun folderName(resolver: ContentResolver, tree: Uri): String? {
    val top = buildDocumentUriUsingTree(tree, getTreeDocumentId(tree))
    return resolver.query(top, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }
}

/** The most entries that a search walks. Breadth first, so the entries that it omits are the deepest. */
const val WALK_LIMIT = 5_000

/** An entry found below a folder, with the subfolders between that folder and it, outermost first. */
data class FoundEntry(val entry: LibraryEntry, val parents: List<Subfolder>)

/**
 * Everything below [folderId] in [tree]: one query per folder, breadth first, at most [limit] entries.
 * It skips a subfolder that it cannot read, and continues. Blocking: do not call it on the main thread.
 */
@Suppress("TooGenericExceptionCaught") // Another app's folder can fail in any way: that folder is left out.
fun walkFolder(
    resolver: ContentResolver,
    tree: Uri,
    folderId: String = getTreeDocumentId(tree),
    limit: Int = WALK_LIMIT,
    stopped: () -> Boolean = { false },
    unreadable: (folderId: String) -> Unit = {},
): List<FoundEntry> {
    val found = mutableListOf<FoundEntry>()
    val queue = ArrayDeque(listOf(folderId to emptyList<Subfolder>()))
    while (queue.isNotEmpty() && found.size < limit && !stopped()) {
        val (id, parents) = queue.removeFirst()
        val entries = try {
            listFolder(resolver, tree, id)
        } catch (e: Exception) {
            // The folder of another app can fail in any way. Leave out this one, and list the rest.
            Diagnostics.w("Can't list a folder", e)
            unreadable(id)
            null
        } ?: continue
        for (entry in entries) {
            if (found.size >= limit) break
            found += FoundEntry(entry, parents)
            if (entry is Subfolder) queue.addLast(entry.documentId to parents + entry)
        }
    }
    return found
}

/**
 * What a folder holds to import: its PDFs, each with the folders that it is in, from the folder's own down. Thus a
 * folder imports as a folder of its own. [complete] is false when the walk stopped at [WALK_LIMIT] entries, so PDFs
 * after it are missing. [unreadable] holds the folders in it that Volti could not read. Their PDFs are missing too.
 */
class FolderPdfs(val uris: List<Uri>, val folders: List<List<String>>, val complete: Boolean, val unreadable: Int)

/** The PDFs in the folder [tree] and its subfolders. Blocking, not for the main thread. Throws if it is unreadable. */
fun pdfsIn(resolver: ContentResolver, tree: Uri): FolderPdfs {
    val top = folderName(resolver, tree) ?: throw java.io.IOException("Can't read the folder's name")
    var unreadable = 0
    val topId = getTreeDocumentId(tree)
    // Volti cannot list the folder itself. Thus it cannot read any of it, not only some of the folders in it.
    val found = walkFolder(
        resolver,
        tree,
        unreadable = { if (it == topId) throw java.io.IOException("Can't list the folder") else unreadable++ },
    )
    val pdfs = found.mapNotNull { entry ->
        (entry.entry as? Score)?.let { it.uri to listOf(top) + entry.parents.map { parent -> parent.name } }
    }
    return FolderPdfs(pdfs.map { it.first }, pdfs.map { it.second }, complete = found.size < WALK_LIMIT, unreadable)
}

/** Lower case, with no accents. "Händel" and "handel" are the same for someone who types on a stand. */
internal fun searchable(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

/** The words of a search, made [searchable]. */
internal fun searchWords(query: String): List<String> = searchable(query).split(' ').filter { it.isNotBlank() }

/**
 * Every word is in the entry's name or in a folder on its path. "bach viool" finds Bach/Viool 1.pdf.
 * Volti matches each name separately, so nothing matches the separator between them.
 */
internal fun matchesWords(words: List<String>, names: List<String>): Boolean =
    words.isNotEmpty() && words.all { word -> names.any { word in it } }
