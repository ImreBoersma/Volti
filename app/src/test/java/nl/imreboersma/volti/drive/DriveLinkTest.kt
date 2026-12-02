package nl.imreboersma.volti.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DriveLinkTest {
    private val id = "1FKt5mZ7Ht-HehtD8IIAvBO9X3b3DLeOA"

    @Test
    fun sharedFolderLinks() {
        assertEquals(
            "a shared link",
            DriveFolderLink(id),
            parseFolderLink("https://drive.google.com/drive/folders/$id?usp=sharing"),
        )
        assertEquals("a plain link", DriveFolderLink(id), parseFolderLink("https://drive.google.com/drive/folders/$id"))
        assertEquals(
            "a link with spaces and an account",
            DriveFolderLink(id),
            parseFolderLink("  https://drive.google.com/drive/u/1/folders/$id/  "),
        )
        assertEquals("an open link", DriveFolderLink(id), parseFolderLink("https://drive.google.com/open?id=$id"))
        assertEquals("the id alone", DriveFolderLink(id), parseFolderLink(id))
    }

    @Test
    fun theResourceKeyComesAlong() {
        assertEquals(
            "the folder with its key",
            DriveFolderLink(id, "0-abcDEF123_xyz"),
            parseFolderLink("https://drive.google.com/drive/folders/$id?resourcekey=0-abcDEF123_xyz&usp=sharing"),
        )
    }

    @Test
    fun anythingElseIsNotAFolder() {
        assertNull("a file", parseFolderLink("https://drive.google.com/file/d/$id/view")) // A file, not a folder.
        assertNull("not HTTPS", parseFolderLink("http://drive.google.com/drive/folders/$id")) // Not HTTPS.
        assertNull("another site", parseFolderLink("https://evil.example/drive/folders/$id"))
        assertNull("a site posing as Drive", parseFolderLink("https://drive.google.com.evil.example/drive/folders/$id"))
        assertNull("no id", parseFolderLink("https://drive.google.com/drive/folders/"))
        assertNull(
            "a query in the id",
            parseFolderLink("https://drive.google.com/drive/folders/abc' or name contains 'x"),
        )
        assertNull("a word", parseFolderLink("Harmonie"))
        assertNull("nothing", parseFolderLink(""))
    }
}
