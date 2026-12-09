package nl.imreboersma.volti.ui

import nl.imreboersma.volti.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** Rename says where its name comes from. The hook's emulator has no PDF text, so only this test sees each line. */
class SourceLineTest {
    @Test
    fun eachSourceHasItsLine() {
        assertEquals(R.string.reading_first_page, sourceLine(NameSuggestion("f")))
        assertEquals(R.string.from_file_name, sourceLine(NameSuggestion("f", null, done = true, scan = true)))
        assertEquals(
            R.string.from_scan,
            sourceLine(NameSuggestion("f", "Farandole - F Horn", done = true, scan = true)),
        )
        assertEquals(R.string.from_first_page, sourceLine(NameSuggestion("f", "Farandole - F Horn", done = true)))
    }
}
