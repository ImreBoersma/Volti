package nl.imreboersma.volti.backup

import nl.imreboersma.volti.annotate.AnnotationStroke
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupStrokesTest {
    /** One stroke's bytes shared by all of them: the total counts, not the memory. */
    private val largest = ByteArray(MAX_STROKE_BYTES)

    private fun strokes(count: Int, inputs: ByteArray = largest) =
        List(count) { AnnotationStroke("s$it", "file:f", 0, 0, 1f, inputs) }

    @Test
    fun strokesUpToTheLimitFit() = assertTrue(strokesFit(strokes((MAX_TOTAL_BYTES / MAX_STROKE_BYTES).toInt())))

    @Test
    fun oneStrokeOverTheTotalDoesNotFit() =
        assertFalse(strokesFit(strokes((MAX_TOTAL_BYTES / MAX_STROKE_BYTES).toInt() + 1)))

    @Test
    fun aStrokeTooLargeForARowDoesNotFit() = assertFalse(strokesFit(strokes(1, ByteArray(MAX_STROKE_BYTES + 1))))
}
