package nl.imreboersma.volti.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class BackupFormatTest {
    @Test
    fun aBackupReadsBackAsItWasWritten() {
        val content = BackupContent(
            BACKUP_FORMAT,
            made = 1,
            ensembles = listOf(BackupEnsemble(1, "Harmonie", "Horn 1", folderId = "folderAAAAAA", colour = "Ochre")),
            files = listOf(BackupFile(1, "f", name = "Bolero.pdf", md5 = "a".repeat(32), size = 9, mine = true)),
            jumps = listOf(BackupJump("j", "file:f", 4, 1f, 2f, 1, 3f, 4f, 0)),
            settings = BackupSettings(cropMargins = false, forgotten = setOf("horn\u0000concert")),
        )
        assertEquals(content, decodeBackup(encodeBackup(content)))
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

    private fun refused(problem: BackupProblem, text: String) {
        try {
            decodeBackup(text)
            fail("read $text")
        } catch (e: BackupRejected) {
            assertEquals(problem, e.problem)
        }
    }
}
