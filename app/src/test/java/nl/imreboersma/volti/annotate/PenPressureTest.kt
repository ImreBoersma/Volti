package nl.imreboersma.volti.annotate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PenPressureTest {
    @Test
    fun theWholeRangeLandsWhereInkThickensTheLine() {
        assertEquals("the lightest touch", 0.8f, penPressure(0f), 1e-6f)
        assertEquals("the hardest press", 1.0f, penPressure(1f), 1e-6f)
    }

    @Test
    fun writingPressureAlreadyMakesADifference() {
        // Light and normal writing used to both stay under 0.8: one weight.
        assertTrue("normal writing heavier than light", penPressure(0.4f) - penPressure(0.2f) > 0.03f)
    }

    @Test
    fun outOfRangePressureIsClamped() {
        assertEquals("above the range, the hardest", 1.0f, penPressure(1.3f), 1e-6f)
        assertEquals("below the range, the lightest", 0.8f, penPressure(-0.1f), 1e-6f)
    }
}
