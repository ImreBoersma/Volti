package nl.imreboersma.volti.drive

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val FOLDER_TYPE = "application/vnd.google-apps.folder"
const val PDF_TYPE = "application/pdf"

/** One file or folder as Drive's `files.list` returns it, with only the fields Volti asks for. */
@Serializable
data class DriveFile(
    val id: String,
    val name: String,
    val mimeType: String,
    /** Changes with every new version of the content. Absent for folders. */
    val md5Checksum: String? = null,
    /** Bytes, as a string in Drive's JSON. Absent for folders. */
    val size: String? = null,
    val resourceKey: String? = null,
)

@Serializable
data class DrivePage(val files: List<DriveFile> = emptyList(), val nextPageToken: String? = null)

private val json = Json { ignoreUnknownKeys = true }

fun parsePage(body: String): DrivePage = json.decodeFromString(body)

/** The folder's own name, from `files.get`. */
@Serializable
data class DriveFolderInfo(val name: String, val mimeType: String)

fun parseFolderInfo(body: String): DriveFolderInfo = json.decodeFromString(body)

/** A PDF found in the folder, with the names of the subfolders on the way to it (empty: at the top). */
data class DriveEntry(val file: DriveFile, val folders: List<String>)

/** What a walk found. [stopped] means that it hit the limit, so the deepest files are missing. */
data class DriveListing(val pdfs: List<DriveEntry>, val folders: Int, val stopped: Boolean)

/** The same limit as the local folder walk. A folder this big is a mistake, not a library. */
const val DRIVE_WALK_LIMIT = 5000

/**
 * Every PDF in [root] and its subfolders, breadth first so the top levels are complete if the [limit] stops it.
 * It ignores other file types, shortcuts included, and anything whose id is not a well-formed Drive id, because ids
 * go into the next query. It drops a resource key that is not well-formed, because it goes into a request's header.
 * It walks a folder in two places only once. Pages have a limit too. An answer that always says there is more, with
 * nothing in it, stops as a folder that is too big does.
 * [list] fetches one page of the children of a folder.
 */
suspend fun walkDriveFolder(
    root: DriveFolderLink,
    limit: Int = DRIVE_WALK_LIMIT,
    list: suspend (folder: DriveFolderLink, pageToken: String?) -> DrivePage,
): DriveListing = DriveWalk(root, limit, list).run()

/** One [walkDriveFolder]: what it found so far, and how far it is from its limits. */
private class DriveWalk(
    root: DriveFolderLink,
    private val limit: Int,
    private val list: suspend (folder: DriveFolderLink, pageToken: String?) -> DrivePage,
) {
    private val pdfs = mutableListOf<DriveEntry>()
    private val seen = mutableSetOf(root.id)
    private val queue = ArrayDeque(listOf(root to emptyList<String>()))
    private var folders = 0
    private var entries = 0
    private var pages = 0

    suspend fun run(): DriveListing {
        var going = true
        while (going && queue.isNotEmpty()) {
            val (folder, path) = queue.removeFirst()
            going = walk(folder, path)
        }
        return DriveListing(pdfs, folders, stopped = !going)
    }

    /** One folder, page by page. False after a limit stopped the walk. */
    private suspend fun walk(folder: DriveFolderLink, path: List<String>): Boolean {
        var going: Boolean
        var token: String? = null
        do {
            // Each folder takes a page, and each page should bring something. More than that means that Drive loops.
            going = ++pages <= 2 * limit
            if (going) {
                val page = list(folder, token)
                going = page.files.all { take(it, path) }
                token = page.nextPageToken.takeIf { it != token } // The same token again would list the same page.
            }
        } while (going && token != null)
        return going
    }

    /** One listed file or folder. False when there are more than [limit]. */
    private fun take(listed: DriveFile, path: List<String>): Boolean {
        if (++entries > limit) return false
        val file = listed.copy(resourceKey = listed.resourceKey?.takeIf(::isDriveId))
        when {
            !isDriveId(file.id) -> Unit

            file.mimeType == FOLDER_TYPE -> if (seen.add(file.id)) {
                folders++
                queue.addLast(DriveFolderLink(file.id, file.resourceKey) to path + file.name)
            }

            file.mimeType == PDF_TYPE -> pdfs += DriveEntry(file, path)
        }
        return true
    }
}
