package nl.imreboersma.volti.drive

import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.db.EnsembleFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID

/** A megabyte, as Android counts storage, is 1024 × 1024 bytes. */
const val BYTES_PER_MB = 1024L * 1024

/** The largest PDF that Volti downloads. A 200 dpi scan of a long part is tens of MB. This limit is much larger. */
const val MAX_PDF_BYTES = 200 * BYTES_PER_MB

/**
 * The space that stays free on the tablet after a download, so that the copy never fills the tablet. This space is in
 * addition to the reserve of Android, which the free space of [PdfStore] already excludes. With 500 MB, Volti refused a
 * 17 kB part on a tablet with 453 MB free.
 */
const val KEEP_FREE_BYTES = 100 * BYTES_PER_MB

/**
 * The rows of the ensemble after a walk of its folder found [found]:
 * - Volti adds new PDFs, but does not download them yet.
 * - Names, folders and the version in Drive follow Drive. What is on the tablet, and what I saw, stay as they were.
 *   Downloads and the opening of the score change those.
 * - Volti drops what is no longer there, unless I opened it or marked it mine. Then it stays, marked removed.
 * - If the walk was not [complete], the rows that it did not reach stay as they are.
 * - New PDFs get null as [addedAt] on the first sync of the ensemble, because nothing counts as new then.
 * - Imported files are not from Drive. They stay exactly as they are.
 * Volti excludes PDFs without a well-formed checksum. Drive gives a checksum for every uploaded file, and it becomes a
 * file name. A PDF in two subfolders counts once, in the first.
 */
fun reconcile(
    ensembleId: Long,
    old: List<EnsembleFile>,
    found: List<DriveEntry>,
    complete: Boolean = true,
    addedAt: Long? = null,
): List<EnsembleFile> {
    val (imported, fromDrive) = old.partition { it.imported }
    val before = fromDrive.associateBy { it.fileId }
    // Only entries with a well-formed checksum, because the checksum names the file on the tablet. The checked checksum
    // stays next to its entry.
    val checked = found.mapNotNull { entry -> entry.file.md5Checksum?.takeIf { it.matches(MD5) }?.let { entry to it } }
    val now = checked.distinctBy { (entry, _) -> entry.file.id }.map { (entry, md5) ->
        val file = entry.file
        val size = file.size?.toLongOrNull() ?: 0
        before[file.id]?.copy(
            resourceKey = file.resourceKey,
            name = file.name,
            folders = entry.folders,
            md5 = md5,
            size = size,
            removed = false,
        ) ?: EnsembleFile(
            ensembleId,
            file.id,
            file.resourceKey,
            file.name,
            entry.folders,
            md5,
            size,
            addedAt = addedAt,
        )
    }
    val seen = now.mapTo(HashSet()) { it.fileId }
    val missing = fromDrive.filter { it.fileId !in seen }
    return imported + now + when {
        !complete -> missing

        // Mine, but never downloaded. There is nothing to play from, so it goes like the rest.
        else -> missing.filter { it.seenMd5 != null || (it.mine && it.localMd5 != null) }.map {
            it.copy(
                removed = true,
            )
        }
    }
}

private val MD5 = Regex("[0-9a-f]{32}")

/** Why Volti did not accept, download or import a PDF. */
enum class Rejection { TooLarge, NotAPdf, WrongChecksum, NoSpace, Unreadable }

class DownloadRejected(val reason: Rejection, message: String) : IOException(message)

/** [name], or with " (2)", " (3)"… before its extension when [taken] has it. Files in a folder never share a name. */
fun freeName(name: String, taken: Set<String>): String {
    if (name !in taken) return name
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    return generateSequence(2) { it + 1 }.map { "${name.take(dot)} ($it)${name.drop(dot)}" }.first { it !in taken }
}

/**
 * Copies [input] to [target]. The copy has a maximum of [limit] bytes, starts like a PDF (`%PDF-` within the first 1024
 * bytes, as the format allows), and has md5 [expectedMd5] when given. Volti deletes and rejects any other copy. Thus
 * what arrives on the tablet is what Drive said it would be. [check] runs between buffers and can throw to stop (a
 * cancelled sync). Returns the md5.
 */
@Suppress("TooGenericExceptionCaught") // Clean-up, then rethrow. The caller still gets what went wrong.
fun copyChecked(
    input: InputStream,
    target: File,
    expectedMd5: String?,
    limit: Long = MAX_PDF_BYTES,
    check: () -> Unit = {
    },
): String {
    val digest = MessageDigest.getInstance("MD5")
    try {
        target.outputStream().use { out ->
            requirePdf(copyCounted(input, out, digest, limit, check))
            // On the disk before it gets the name of its version. After a power cut, a file with that name is whole.
            out.fd.sync()
        }
        val md5 = digest.digest().joinToString("") { "%02x".format(it) }
        requireMd5(md5, expectedMd5)
        return md5
    } catch (e: Exception) {
        target.delete()
        throw e
    }
}

/** How much Volti reads at a time, and how much of the start it keeps. The format allows `%PDF-` within 1024 bytes. */
private const val COPY_BUFFER_BYTES = 64 * 1024
private const val PDF_HEAD_BYTES = 1024

/** [input] into [out] and [digest], at most [limit] bytes, [check] between buffers. Returns the file's start. */
private fun copyCounted(
    input: InputStream,
    out: java.io.OutputStream,
    digest: MessageDigest,
    limit: Long,
    check: () -> Unit,
): ByteArray {
    val buffer = ByteArray(COPY_BUFFER_BYTES)
    val head = ByteArray(PDF_HEAD_BYTES)
    var headSize = 0
    var total = 0L
    while (true) {
        check()
        val n = input.read(buffer)
        if (n < 0) break
        total += n
        if (total > limit) throw DownloadRejected(Rejection.TooLarge, "Larger than ${limit / BYTES_PER_MB} MB")
        if (headSize < head.size) {
            val take = minOf(n, head.size - headSize)
            System.arraycopy(buffer, 0, head, headSize, take)
            headSize += take
        }
        digest.update(buffer, 0, n)
        out.write(buffer, 0, n)
    }
    return head.copyOf(headSize)
}

private fun requirePdf(head: ByteArray) {
    if (!head.decodeToString().contains("%PDF-")) throw DownloadRejected(Rejection.NotAPdf, "Not a PDF")
}

private fun requireMd5(md5: String, expected: String?) {
    if (expected != null && !md5.equals(expected, ignoreCase = true)) {
        throw DownloadRejected(Rejection.WrongChecksum, "Checksum doesn't match")
    }
}

/**
 * Whether a sync downloads this part. It downloads a part from Drive that I play or opened, when its version in Drive
 * is not [here]. It also downloads the part when only the row says that the version is here. After a power cut, the row
 * can be on the disk and its file not. It does not download a part that is too large to keep. Every sync would refuse
 * it, and when I open it, Volti says why.
 */
internal fun EnsembleFile.toDownload(here: Boolean) = !removed && !imported && size <= MAX_PDF_BYTES &&
    (localMd5 != md5 || !here) && (mine || seenMd5 != null)

/**
 * Volti refuses a part before its transfer when Drive says that it is larger than [MAX_PDF_BYTES]. Otherwise Volti
 * would discard it at the end, at every sync.
 */
fun requireNotTooLarge(size: Long) {
    if (size > MAX_PDF_BYTES) throw DownloadRejected(Rejection.TooLarge, "Larger than $MAX_PDF_BYTES bytes")
}

/**
 * Where the PDFs live. There is one file for each version, named by its md5. [freeBytes] is the space that a download
 * can use. On the tablet, that is what Android can make free, cached data of other apps included.
 */
class PdfStore(private val dir: File, private val freeBytes: () -> Long) {
    fun fileFor(md5: String): File = File(dir, "$md5.pdf")

    fun has(md5: String) = fileFor(md5).isFile

    /**
     * The sizes of the downloads in progress. A download next to them leaves room for them too. To be safe, what they
     * already wrote counts twice.
     */
    private var reserved = 0L

    /** The space that a copy can use. [KEEP_FREE_BYTES] and the downloads in progress are not part of it. */
    @Synchronized
    private fun room() = freeBytes() - reserved - KEEP_FREE_BYTES

    /**
     * Downloads version [md5] next to the store, in the same way as an import copy. A transfer can take a minute, and
     * Volti does not hold the store during that time. The copy passed [copyChecked]. [keep] then adds it to the store.
     */
    fun download(md5: String, size: Long, input: InputStream, check: () -> Unit = {}): File {
        requireNotTooLarge(size)
        incoming.mkdirs()
        val room = synchronized(this) {
            room().also {
                if (it < size) throw DownloadRejected(Rejection.NoSpace, "Not enough space on this device")
                reserved += size
            }
        }
        try {
            val temp = File(incoming, "${UUID.randomUUID()}.tmp")
            copyWithinRoom(input, temp, md5, room, check)
            return temp
        } finally {
            synchronized(this) { reserved -= size }
        }
    }

    /**
     * [copyChecked], but it stops where the copy would leave less than [KEEP_FREE_BYTES]. Volti does not know the size
     * of a share before the copy, and the size from Drive can be missing.
     */
    private fun copyWithinRoom(input: InputStream, target: File, md5: String?, room: Long, check: () -> Unit): String {
        try {
            return copyChecked(input, target, md5, limit = minOf(MAX_PDF_BYTES, room), check = check)
        } catch (e: DownloadRejected) {
            if (e.reason == Rejection.TooLarge && room < MAX_PDF_BYTES) {
                throw DownloadRejected(Rejection.NoSpace, "Not enough space on this device")
            }
            throw e
        }
    }

    /** Where Volti first copies imports. Outside the store, so a clean-up cannot remove one during the copy. */
    private val incoming = File(dir.parentFile, "${dir.name}-incoming")

    /**
     * Copies a PDF from the device or another app next to the store, with the same limits as a download. Returns the
     * copy and its md5. Slow input (a cloud provider) blocks nothing. [keep] then adds it to the store.
     */
    fun receive(input: InputStream, check: () -> Unit = {}): Pair<File, String> {
        incoming.mkdirs()
        val room = room()
        if (room < 0) throw DownloadRejected(Rejection.NoSpace, "Not enough space on this device")
        val temp = File(incoming, "${UUID.randomUUID()}.tmp")
        return temp to copyWithinRoom(input, temp, md5 = null, room, check)
    }

    /** Moves a [receive]d copy into the store, named by its [md5]. The store keeps the same PDF only once. */
    fun keep(copy: File, md5: String) {
        dir.mkdirs()
        if (has(md5)) {
            copy.delete()
        } else if (!copy.renameTo(fileFor(md5))) {
            copy.delete()
            throw IOException("Can't store an imported PDF")
        } else {
            syncDir()
        }
    }

    /** Writes the new name to the disk too, before a row points at it. After a power cut, the file has that name. */
    private fun syncDir() {
        try {
            FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (e: IOException) {
            Diagnostics.w("Can't write the store's folder to the disk", e) // Then the next sync fetches it again.
        }
    }

    /**
     * A [receive]d copy, or the list of an import, by its file name. The folder exists also when Volti copied nothing.
     * A share that Volti could not read still has a list, which says so.
     */
    fun incoming(name: String): File {
        incoming.mkdirs()
        return File(incoming, File(name).name)
    }

    /** Copies from before [olderThan]. Volti never imported them and never deleted them. */
    fun clearIncoming(olderThan: Long) {
        incoming.listFiles()?.forEach { if (it.lastModified() < olderThan) it.delete() }
    }

    /** Deletes every version not in [inUse], and downloads that never finished. */
    fun keepOnly(inUse: Set<String>) {
        dir.listFiles()?.forEach { file ->
            val md5 = file.name.removeSuffix(".pdf")
            if (file.name.endsWith(".tmp") || md5 !in inUse) file.delete()
        }
    }
}
