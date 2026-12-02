package nl.imreboersma.volti.ui

import nl.imreboersma.volti.ui.components.NAME_CHARS
import nl.imreboersma.volti.ui.components.inSentence
import org.junit.Assert.assertEquals
import org.junit.Test

class InSentenceTest {
    @Test
    fun aNameInASentenceIsOneLineAndCutOff() {
        assertEquals("on one line, spaces single", "Bolero - Hoorn 1.pdf", inSentence("Bolero\n- Hoorn  1.pdf"))
        val long = inSentence("lang ".repeat(400))
        assertEquals("a long name cut off", NAME_CHARS, long.length)
        assertEquals("ending in an ellipsis", '…', long.last())
    }
}
