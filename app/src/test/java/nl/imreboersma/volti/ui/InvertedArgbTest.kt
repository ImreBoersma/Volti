package nl.imreboersma.volti.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import nl.imreboersma.volti.ui.theme.Cream
import nl.imreboersma.volti.ui.theme.Ink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #117: the ink I draw with white on black gets the colour that the shader gives the page. */
class InvertedArgbTest {
    @Test
    fun blackInkIsCreamAndPaperIsInk() {
        assertEquals(Cream.toArgb(), invertedArgb(Color.Black.toArgb(), paper = 1f))
        assertEquals(Ink.toArgb(), invertedArgb(Color.White.toArgb(), paper = 1f))
    }

    @Test
    fun aRedPenStaysRedAndLighter() {
        val red = Color(invertedArgb(Color(0xFFC62828).toArgb(), paper = 1f))
        assertTrue("red: $red", red.red > 0.9f && red.green < 0.6f && red.blue < 0.6f)
    }

    @Test
    fun theHighlighterKeepsItsSeeThrough() {
        assertEquals(0x66, invertedArgb(0x66FFEB3B, paper = 1f) ushr 24)
    }
}
