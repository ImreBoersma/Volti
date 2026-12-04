package nl.imreboersma.volti.backup

import nl.imreboersma.volti.annotate.AnnotationStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class BackupStrokesTest {
    /** All of them share the bytes of one stroke. The total counts, not the memory. */
    private val largest = ByteArray(MAX_STROKE_BYTES)

    private fun strokes(count: Int, inputs: ByteArray = largest) =
        List(count) { AnnotationStroke("s$it", "file:f", 0, 0, 1f, inputs) }

    @Test
    fun strokesUpToTheLimitFit() = assertTrue(strokesFit(strokes((MAX_TOTAL_BYTES / MAX_STROKE_BYTES).toInt())))

    @Test
    fun aStrokeWithALongIdDoesNotFit() =
        assertFalse(strokesFit(strokes(1, ByteArray(1)).map { it.copy(scoreKey = "x".repeat(1_000)) }))

    @Test
    fun oneStrokeOverTheTotalDoesNotFit() =
        assertFalse(strokesFit(strokes((MAX_TOTAL_BYTES / MAX_STROKE_BYTES).toInt() + 1)))

    @Test
    fun aStrokeTooLargeForARowDoesNotFit() = assertFalse(strokesFit(strokes(1, ByteArray(MAX_STROKE_BYTES + 1))))

    /**
     * Each id is as long as a record allows. Packed, this is a small file that would fill the memory when Volti reads
     * it.
     */
    @Test
    fun aStrokeWithALongIdIsNoBackup() {
        val bytes = ByteArrayOutputStream().also {
            writeStrokes(
                it,
                strokes(1, ByteArray(1)).map { s -> s.copy(id = "x".repeat(60_000)) },
            )
        }
        try {
            readStrokes(ByteArrayInputStream(bytes.toByteArray()))
            fail("read a stroke with a 60 000 character id")
        } catch (e: BackupRejected) {
            assertEquals(BackupProblem.NotABackup, e.problem)
        }
    }
}
