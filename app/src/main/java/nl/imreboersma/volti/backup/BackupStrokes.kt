package nl.imreboersma.volti.backup

import nl.imreboersma.volti.annotate.AnnotationStroke
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * The strokes, one record after another: their count, then for each its id, score, page, colour, size and
 * androidx.ink's bytes. Not JSON, because years of marks would make Base64 in one string too large to read again.
 * [out] stays open, because it is the zip's entry.
 */
internal fun writeStrokes(out: OutputStream, strokes: List<AnnotationStroke>) {
    val data = DataOutputStream(out)
    data.writeInt(strokes.size)
    for (stroke in strokes) {
        data.writeUTF(stroke.id)
        data.writeUTF(stroke.scoreKey)
        data.writeInt(stroke.page)
        data.writeInt(stroke.color)
        data.writeFloat(stroke.size)
        data.writeInt(stroke.inputs.size)
        data.write(stroke.inputs)
    }
    data.flush()
}

/**
 * The strokes that [writeStrokes] wrote, within bounds. One stroke fits in a database row, and all of them fit
 * in the memory. Anything else is not one of my backups.
 */
internal fun readStrokes(input: InputStream): List<AnnotationStroke> {
    val data = DataInputStream(input)
    try {
        val count = data.readInt()
        within(count in 0..MAX_STROKES)
        val strokes = ArrayList<AnnotationStroke>(minOf(count, INITIAL_CAPACITY))
        var total = 0L
        var around = 0L
        repeat(count) {
            val id = data.readUTF()
            val scoreKey = data.readUTF()
            val page = data.readInt()
            val color = data.readInt()
            val size = data.readFloat()
            val length = data.readInt()
            total += length
            around += around(id, scoreKey)
            within(
                id.length <= MAX_KEY_LENGTH && scoreKey.length <= MAX_KEY_LENGTH && around <= MAX_AROUND_BYTES &&
                    length in 0..MAX_STROKE_BYTES && total <= MAX_TOTAL_BYTES && page >= 0,
            )
            strokes += AnnotationStroke(id, scoreKey, page, color, size, ByteArray(length).also(data::readFully))
        }
        return strokes
    } catch (e: IOException) { // Cut short, or not records at all.
        throw BackupRejected(BackupProblem.NotABackup, "Can't read the strokes", e)
    }
}

/** Whether [readStrokes] accepts [strokes] again. If not, they are not written. */
internal fun strokesFit(strokes: List<AnnotationStroke>): Boolean = strokes.size <= MAX_STROKES &&
    strokes.all { it.id.length <= MAX_KEY_LENGTH && it.scoreKey.length <= MAX_KEY_LENGTH } &&
    strokes.all { it.inputs.size <= MAX_STROKE_BYTES } &&
    strokes.sumOf { it.inputs.size.toLong() } <= MAX_TOTAL_BYTES &&
    strokes.sumOf { around(it.id, it.scoreKey) } <= MAX_AROUND_BYTES

/**
 * The approximate memory that a stroke uses around its bytes: its texts and objects. Volti counts it apart from the
 * bytes, so a backup that an older Volti wrote within [MAX_TOTAL_BYTES] still reads. It has a bound, so a small packed
 * file of long ids cannot fill the memory.
 */
private fun around(id: String, scoreKey: String) = id.length + scoreKey.length + RECORD_OVERHEAD.toLong()

private fun within(ok: Boolean) {
    if (!ok) throw BackupRejected(BackupProblem.NotABackup, "Strokes out of bounds")
}

/** A stroke's bytes stay well within a database row (Android reads at most 2 MB at a time). */
internal const val MAX_STROKE_BYTES = 512 * 1024
internal const val MAX_TOTAL_BYTES = 128L * 1024 * 1024
private const val MAX_STROKES = 2_000_000
private const val INITIAL_CAPACITY = 10_000

/** A stroke's id and score key are short (a UUID, a Drive id or an md5): if longer, it is not one of mine. */
private const val MAX_KEY_LENGTH = 256

/** The objects around a stroke's bytes, so a backup of only tiny strokes is bounded too. */
private const val RECORD_OVERHEAD = 64

/** All that is around the strokes' bytes: room for hundreds of thousands of strokes with real ids. */
private const val MAX_AROUND_BYTES = 64L * 1024 * 1024
