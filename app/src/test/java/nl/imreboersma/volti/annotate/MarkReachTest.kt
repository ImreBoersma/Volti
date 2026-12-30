package nl.imreboersma.volti.annotate

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkReachTest {
    @Test
    fun eachPageReachesFromItsHighestMarkToItsLowest() {
        val half = SYMBOL_SIZE / 2
        val reach = markReach(
            strokes = mapOf(0 to listOf(listOf(Point(0f, 100f), Point(0f, 900f)))),
            symbols = listOf(AnnotationSymbol("a", "score", 1, "Fermata", 0f, 50f, 0)),
            jumps = listOf(AnnotationJump("j", "score", 0, 0f, 1200f, 1, 0f, 700f, 0)),
        )
        assertEquals((100f - half) / PAGE_WIDTH..(1200f + half) / PAGE_WIDTH, reach[0])
        assertEquals((50f - half) / PAGE_WIDTH..(700f + half) / PAGE_WIDTH, reach[1])
    }
}
