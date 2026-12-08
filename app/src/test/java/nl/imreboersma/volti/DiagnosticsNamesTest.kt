package nl.imreboersma.volti

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DiagnosticsNamesTest {
    private val score = "content://com.android.externalstorage.documents/tree/primary%3AOrkest/document/" +
        "primary%3AOrkest%2FHoorn%201.pdf"

    @Test
    fun aFolderUriLeavesNoNameInTheFile() {
        val line = Diagnostics.withoutNames("Can't open $score, page 3")
        assertFalse(line, line.contains("Orkest") || line.contains("Hoorn"))
        assertEquals(
            "the rest of the line stays",
            true,
            line.startsWith("Can't open content://#") && line.endsWith(", page 3"),
        )
    }

    @Test
    fun theSameScoreHasTheSameHash() {
        assertEquals(Diagnostics.withoutNames(score), Diagnostics.withoutNames("($score)").removeSurrounding("(", ")"))
    }

    @Test
    fun aDriveCopyStaysAsItIs() {
        val line = "Can't open file:///data/user/0/nl.imreboersma.volti/files/pdfs/0cc175b9c0f1b6a8.pdf"
        assertEquals(line, Diagnostics.withoutNames(line))
    }
}
