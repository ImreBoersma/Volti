package nl.imreboersma.volti.setlist

import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.NameParts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedSetlistTest {
    private fun piece(position: Int, name: String, parts: NameParts? = null, gone: Boolean = false): SetlistPiece {
        val file = EnsembleFile(1, "f$position", null, name, emptyList(), "0".repeat(32), 1, parts = parts)
        return SetlistPiece(1, "f$position", position, "Harmonie", if (gone) null else file)
    }

    private val pieces = listOf(
        piece(0, "Marten Vos - Morning Bells - Trumpet 1.pdf"),
        piece(1, "scan_0042.pdf", NameParts("Harbour Lights", "Ana Ruiz", "Tom Hale", "Trumpet 1")),
        piece(2, "Gone.pdf", gone = true),
    )

    @Test
    fun theFileHoldsTheNamesInOrderAndNoFileNames() {
        val text = encodeSharedSetlist(sharedSetlist("Spring concert", pieces, NameFormat.COMPOSER_TITLE_PART))

        assertEquals(
            "read back",
            SharedSetlist(
                SHARED_SETLIST_FORMAT,
                "Spring concert",
                listOf(
                    SharedPiece("Morning Bells", "Marten Vos"),
                    SharedPiece("Harbour Lights", "Ana Ruiz", "Tom Hale"),
                ),
            ),
            decodeSharedSetlist(text),
        )
        assertFalse("no file name", text.contains(".pdf") || text.contains("scan_0042"))
        assertFalse("no part", text.contains("Trumpet"))
    }

    @Test
    fun theMessageListsTheTitles() {
        val shared = sharedSetlist("Spring concert", pieces, NameFormat.COMPOSER_TITLE_PART)

        assertEquals("Spring concert:\n1. Morning Bells\n2. Harbour Lights", shared.message())
    }

    @Test
    fun theFileNameIsTheSetlistsName() {
        val shared = SharedSetlist(SHARED_SETLIST_FORMAT, "Spring/summer: 2027 ", emptyList())

        assertEquals("Spring_summer_ 2027.volti", shared.fileName())
        val long = shared.copy(name = "\uD83C\uDFBA".repeat(300)).fileName()
        assertTrue("a long name fits a file system: ${long.toByteArray().size} bytes", long.toByteArray().size <= 255)
        assertEquals("a name of only spaces", "setlist.volti", shared.copy(name = "   ").fileName())
    }

    @Test
    fun theFileSaysWhatItIs() {
        val text = encodeSharedSetlist(SharedSetlist(SHARED_SETLIST_FORMAT, "Spring concert", emptyList()))

        assertTrue(text, text.contains(""""kind":"volti-setlist"""") && text.contains(""""format":1"""))
    }
}
