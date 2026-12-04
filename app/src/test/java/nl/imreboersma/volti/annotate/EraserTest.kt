package nl.imreboersma.volti.annotate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EraserTest {
    private val line = listOf(Point(0f, 0f), Point(100f, 0f), Point(100f, 100f))

    @Test
    fun theEraserTouchesAStrokeAnywhereAlongIt() {
        assertTrue("beside the first segment", touches(line, Point(50f, 5f), 10f))
        assertTrue("beside the second", touches(line, Point(105f, 60f), 10f))
        assertFalse("inside the corner, away from both", touches(line, Point(50f, 50f), 10f))
    }

    @Test
    fun beyondTheEndsIsMeasuredToTheEnd() {
        assertTrue("just past the end", touches(line, Point(-8f, 0f), 10f))
        assertFalse("too far past the end", touches(line, Point(-15f, 0f), 10f))
    }

    @Test
    fun theEraserTouchesASymbolAnywhereOnIt() {
        val center = Point(100f, 100f)
        assertTrue("its middle", touchesSymbol(center, Point(100f, 100f), 0f))
        assertTrue("its edge", touchesSymbol(center, Point(100f + SYMBOL_SIZE / 2, 100f), 0f))
        // Just beside, with the eraser's width.
        assertTrue("just beside it", touchesSymbol(center, Point(100f + SYMBOL_SIZE / 2 + 9f, 100f), 10f))
        assertFalse("well beside it", touchesSymbol(center, Point(100f + SYMBOL_SIZE, 100f), 10f))
    }

    @Test
    fun aStoredSymbolIsReadByNameAndAnUnknownOneIsLeftOut() {
        assertEquals("read by its name", Symbol.Fermata, Symbol.named("Fermata"))
        assertNull("an unknown one left out", Symbol.named("Coda")) // For example, from a later version.
        assertTrue("mf is a dynamic", Symbol.MF.dynamic)
        assertFalse("a sharp is no dynamic", Symbol.Sharp.dynamic)
    }

    @Test
    fun aDotIsAStrokeToo() {
        assertTrue("a dot of one point", touches(listOf(Point(10f, 10f)), Point(12f, 10f), 5f))
        assertTrue("a dot of two same points", touches(listOf(Point(10f, 10f), Point(10f, 10f)), Point(12f, 10f), 5f))
    }
}
