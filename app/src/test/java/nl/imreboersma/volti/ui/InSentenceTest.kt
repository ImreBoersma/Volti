package nl.imreboersma.volti.ui

import nl.imreboersma.volti.ui.components.NAME_CHARS
import nl.imreboersma.volti.ui.components.inSentence
import nl.imreboersma.volti.ui.components.initial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class InSentenceTest {
    @Test
    fun aNameInASentenceIsOneLineAndCutOff() {
        assertEquals("on one line, spaces single", "Bolero - Hoorn 1.pdf", inSentence("Bolero\n- Hoorn  1.pdf"))
        val long = inSentence("lang ".repeat(400))
        assertEquals("a long name cut off", NAME_CHARS, long.length)
        assertEquals("ending in an ellipsis", '…', long.last())
    }

    /** An emoji is two UTF-16 units: cut between them, it draws as a broken sign. */
    @Test
    fun aNameIsCutBetweenCharactersNotInsideOne() {
        val long = inSentence("a".repeat(NAME_CHARS - 2) + "🎺🎺🎺")
        assertFalse("no half emoji before the ellipsis", long.dropLast(1).last().isHighSurrogate())
        assertEquals("the badge shows the whole emoji", "🎺", initial(" 🎺 Brass"))
        assertEquals("or the first letter", "H", initial("harmonie"))
        assertEquals("nothing for no name", "", initial(" "))
    }
}
