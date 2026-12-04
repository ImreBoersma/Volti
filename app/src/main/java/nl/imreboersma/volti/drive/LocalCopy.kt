package nl.imreboersma.volti.drive

import android.util.Log
import nl.imreboersma.volti.db.EnsembleFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID

/** A megabyte, as Android counts storage: 1024 × 1024 bytes. */
const val BYTES_PER_MB = 1024L * 1024

/** Largest PDF Volti downloads. A 200 dpi scan of a long part is tens of MB; this is well past that. */
const val MAX_PDF_BYTES = 200 * BYTES_PER_MB

/**
 * Left free on the tablet after a download, so the copy never fills it up. On top of Android's own reserve, which
 * [PdfStore]'s free space already leaves out; 500 MB refused a 17 kB part on a tablet with 453 MB free.
 */
const val KEEP_FREE_BYTES = 100 * BYTES_PER_MB

/**
 * The ensemble's rows after a walk of its folder found [found]:
 * - new PDFs are added, not yet downloaded;
 * - names, folders and the version in Drive follow Drive; what is on the tablet, and what I saw, stay as they were
 *   (downloads and opening the score change those);
 * - what is no longer there is dropped, unless I opened it or marked it mine: then it stays, marked removed;
 * - unless the walk was not [complete]: then what it didn't reach is left as it is;
 * - new PDFs get [addedAt]: null on the ensemble's first sync, where nothing counts as new;
 * - imported files aren't Drive's: they stay exactly as they are.
 * PDFs without a well-formed checksum are left out (Drive gives one for every uploaded file; it becomes a file name),
 * and a PDF in two subfolders counts once, in the first.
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
    // Only with a well-formed checksum: it names the file on the tablet. Kept beside the entry, checked.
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

        // Mine but never downloaded: nothing to play from, so it goes like the rest.
        else -> missing.filter { it.seenMd5 != null || (it.mine && it.localMd5 != null) }.map {
            it.copy(
                removed = true,
            )
        }
    }
}

private val MD5 = Regex("[0-9a-f]{32}")

/** Why a PDF wasn't taken in, downloaded or imported. */
enum class Rejection { TooLarge, NotAPdf, WrongChecksum, NoSpace, Unreadable }

class DownloadRejected(val reason: Rejection, message: String) : IOException(message)

/** [name], or with " (2)", " (3)"… before its extension when [taken] has it: two files in a folder never share a name. */
fun freeName(name: String, taken: Set<String>): String {
    if (name !in taken) return name
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    return generateSequence(2) { it + 1 }.map { "${name.take(dot)} ($it)${name.drop(dot)}" }.first { it !in taken }
}

/**
 * Copies [input] to [target]: at most [limit] bytes, starting like a PDF (`%PDF-` within the first 1024 bytes, as
 * the format allows), with md5 [expectedMd5] when given. Anything else is deleted and rejected: what lands on the
 * tablet is what Drive said it would be. [check] runs between buffers and may throw to stop (a cancelled sync).
 * Returns the md5.
 */
@Suppress("TooGenericExceptionCaught") // Clean-up, then rethrown: whatever went wrong still reaches the caller.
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
            // On the disk before it can get its version's name: after a power cut, a file under that name is whole.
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

/** How much is read at a time, and how much of the start is kept: the format allows `%PDF-` within 1024 bytes. */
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
 * Whether a sync downloads this part: one from Drive I play or opened, whose version there isn't [here]. Also when
 * the row says it is: after a power cut the row can be on the disk and its file not. Not one too large to keep: it
 * would be refused at every sync, and opening it says why.
 */
internal fun EnsembleFile.toDownload(here: Boolean) = !removed && !imported && size <= MAX_PDF_BYTES &&
    (localMd5 != md5 || !here) && (mine || seenMd5 != null)

/**
 * A part Drive says is larger than [MAX_PDF_BYTES] is refused before its transfer: it would be thrown away at the
 * end, at every sync.
 */
fun requireNotTooLarge(size: Long) {
    if (size > MAX_PDF_BYTES) throw DownloadRejected(Rejection.TooLarge, "Larger than $MAX_PDF_BYTES bytes")
}

/**
 * Where the PDFs live: one file per version, named by its md5. [freeBytes] is the space a download may use: on the
 * tablet, what Android can make free (cached data of other apps included).
 */
class PdfStore(private val dir: File, private val freeBytes: () -> Long) {
    fun fileFor(md5: String): File = File(dir, "$md5.pdf")

    fun has(md5: String) = fileFor(md5).isFile

    /**
     * The sizes of the downloads on their way: a download beside them leaves room for them too. To be safe, what they
     * wrote already counts twice.
     */
    private var reserved = 0L

    /** The space a copy may use, besides [KEEP_FREE_BYTES] and the downloads on their way. */
    @Synchronized
    private fun room() = freeBytes() - reserved - KEEP_FREE_BYTES

    /**
     * Downloads version [md5] next to the store, as an import is copied: a transfer can take a minute, and the store
     * isn't held meanwhile. The copy passed [copyChecked]; [keep] takes it in.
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
     * [copyChecked], stopping where the copy would leave less than [KEEP_FREE_BYTES]: a share's size isn't known
     * up front, and Drive's may be missing.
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

    /** Where imports are copied first: outside the store, so a clean-up can't sweep one away mid-copy. */
    private val incoming = File(dir.parentFile, "${dir.name}-incoming")

    /**
     * Copies a PDF from the device or another app next to the store, under the same limits as a download: the copy,
     * and its md5. Slow input (a cloud provider) holds up nothing; [keep] then takes it in.
     */
    fun receive(input: InputStream, check: () -> Unit = {}): Pair<File, String> {
        incoming.mkdirs()
        val room = room()
        if (room < 0) throw DownloadRejected(Rejection.NoSpace, "Not enough space on this device")
        val temp = File(incoming, "${UUID.randomUUID()}.tmp")
        return temp to copyWithinRoom(input, temp, md5 = null, room, check)
    }

    /** A [receive]d copy into the store, named by its [md5]; the same PDF twice is stored once. */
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

    /** The new name on the disk too, before a row points at it: after a power cut, the file is there under it. */
    private fun syncDir() {
        try {
            FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (e: IOException) {
            Log.w("Volti", "Can't write the store's folder to the disk", e) // Then the next sync fetches it again.
        }
    }

    /**
     * A [receive]d copy, or an import's list, by its file name. The folder is there also when nothing was copied: a
     * share that couldn't be read still has a list, saying so.
     */
    fun incoming(name: String): File {
        incoming.mkdirs()
        return File(incoming, File(name).name)
    }

    /** Copies from before [olderThan]: never imported, never let go. */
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
