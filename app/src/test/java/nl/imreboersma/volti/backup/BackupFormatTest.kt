package nl.imreboersma.volti.backup

import nl.imreboersma.volti.annotate.TEXT_MARK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupFormatTest {
    @Test
    fun aBackupReadsBackAsItWasWritten() {
        val content = BackupContent(
            BACKUP_FORMAT,
            made = 1,
            ensembles = listOf(BackupEnsemble(1, "Harmonie", "Horn 1", folderId = "folderAAAAAA", color = "Ochre")),
            files = listOf(BackupFile(1, "f", name = "Bolero.pdf", md5 = "a".repeat(32), size = 9, mine = true)),
            jumps = listOf(BackupJump("j", "file:f", 4, 1f, 2f, 1, 3f, 4f, 0)),
            lines = listOf(BackupLines("file:f", "a".repeat(32), 2, listOf(0.1f, 0.5f, 0.9f))),
            settings = BackupSettings(cropMargins = false, forgotten = setOf("horn\u0000concert")),
        )
        assertEquals(content, decodeBackup(encodeBackup(content)))
    }

    /** The colour of an ensemble has the field name "colour" in every backup, also after the code became American. */
    @Test
    fun theColourOfAnEnsembleKeepsItsFieldName() {
        val content = BackupContent(
            BACKUP_FORMAT,
            1,
            ensembles = listOf(BackupEnsemble(1, "H", "Horn", color = "Ochre")),
        )
        val written = encodeBackup(content)
        assertTrue("written as colour, as older backups have it", """"colour":"Ochre"""" in written)
        assertEquals("and read from it", "Ochre", decodeBackup(written).ensembles.single().color)
    }

    @Test
    fun anOlderFormatsMissingFieldsTakeTheirDefaults() {
        assertEquals(BackupContent(1, 5), decodeBackup("""{"format": 1, "made": 5, "something new": true}"""))
    }

    @Test
    fun aNewerFormatIsRefusedBeforeAnythingElseIsRead() =
        refused(BackupProblem.Newer, """{"format": ${BACKUP_FORMAT + 1}, "ensembles": "not a list"}""")

    @Test
    fun withoutAFormatItIsNoBackup() = refused(BackupProblem.NotABackup, """{"made": 5}""")

    @Test
    fun brokenJsonIsNoBackup() = refused(BackupProblem.NotABackup, """{"format": 1, "ensembles": [""")

    @Test
    fun theWrongShapeIsNoBackup() = refused(BackupProblem.NotABackup, """{"format": 1, "made": 5, "ensembles": "x"}""")

    /** A text mark without its text would be a mark that I cannot see, nor rub out. */
    @Test
    fun aTextWithoutItsTextIsNoBackup() {
        val empty = BackupSymbol("t", "local:1", 0, TEXT_MARK, 1f, 1f, 0, text = " ")
        try {
            BackupContent(BACKUP_FORMAT, 0, symbols = listOf(empty)).check()
            fail("took a text without its text")
        } catch (e: BackupRejected) {
            assertEquals(BackupProblem.NotABackup, e.problem)
        }
    }

    /** Drive ids go into the query and headers of Drive. Anything but Drive's own characters is not one of mine. */
    @Test
    fun aDriveIdWithOtherCharactersIsNoBackup() {
        val ensemble = BackupEnsemble(1, "Harmonie", "Horn 1", folderId = "folderAAAAAA", resourceKey = "key\nX")
        try {
            BackupContent(BACKUP_FORMAT, 0, ensembles = listOf(ensemble)).check()
            fail("took a resource key with a new line")
        } catch (e: BackupRejected) {
            assertEquals(BackupProblem.NotABackup, e.problem)
        }
    }

    /** A name only on a piece that is only a name, and not too long: the file is from outside. */
    @Test
    fun aPieceWithANameThatDoesntFitIsNoBackup() {
        val fits = BackupPiece(0, "title:a", "Harbour Lights")
        fun content(piece: BackupPiece) = BackupContent(
            BACKUP_FORMAT,
            0,
            setlists = listOf(BackupSetlist("S", 0, pieces = listOf(piece))),
        )
        content(fits).check()
        listOf(fits.copy(title = "x".repeat(10_000)), fits.copy(fileId = "driveFile1")).forEach { piece ->
            try {
                content(piece).check()
                fail("took $piece")
            } catch (e: BackupRejected) {
                assertEquals(BackupProblem.NotABackup, e.problem)
            }
        }
    }

    /** Borders go down the page, within it, of a version that is an md5. */
    @Test
    fun bordersThatDoNotFitAreNoBackup() {
        val fits = BackupLines("file:f", "a".repeat(32), 0, listOf(0.1f, 0.9f))
        fun content(lines: BackupLines) = BackupContent(BACKUP_FORMAT, 0, lines = listOf(lines))
        content(fits).check()
        listOf(
            fits.copy(borders = listOf(0.9f, 0.1f)),
            fits.copy(borders = listOf(0.1f, 2f)),
            fits.copy(version = "../x"),
            fits.copy(page = -1),
        ).forEach { lines ->
            try {
                content(lines).check()
                fail("took $lines")
            } catch (e: BackupRejected) {
                assertEquals(BackupProblem.NotABackup, e.problem)
            }
        }
    }

    private fun refused(problem: BackupProblem, text: String) {
        try {
            decodeBackup(text)
            fail("read $text")
        } catch (e: BackupRejected) {
            assertEquals(problem, e.problem)
        }
    }
}
