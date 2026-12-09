package nl.imreboersma.volti.ui

import nl.imreboersma.volti.data.Credits
import nl.imreboersma.volti.data.NameFormat
import org.junit.Assert.assertEquals
import org.junit.Test

class SuggestedNameTest {
    private val format = NameFormat.COMPOSER_TITLE_PART
    private val words = mapOf("horn" to "Horn")

    private fun suggestedName(credits: Credits, fileName: String, format: NameFormat) =
        suggestedName(credits, fileName, format) { _, family -> words.getValue(family) }

    @Test
    fun theNameInMyFormat() {
        val page = Credits(composer = "Bizet", title = "Farandole", part = "Horn in F")
        assertEquals("Bizet - Farandole - F Horn", suggestedName(page, "scan.pdf", format))
    }

    @Test
    fun withoutATitleTheFileNameStays() {
        assertEquals(null, suggestedName(Credits(composer = "Bizet", part = "Horn in F"), "Farandole.pdf", format))
    }

    @Test
    fun withoutAPartItComesFromTheFileNameIfItNamesAnInstrument() {
        val page = Credits(composer = "Bizet", title = "Farandole")
        assertEquals("Bizet - Farandole - Horn 1", suggestedName(page, "Farandole_-_Hoorn 1.pdf", format))
        assertEquals("Bizet - Farandole", suggestedName(page, "Concert 2024 - Farandole.pdf", format))
    }
}
