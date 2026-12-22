package nl.imreboersma.volti.ui

import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import nl.imreboersma.volti.annotate.MarkProblem
import nl.imreboersma.volti.drive.DownloadRejected
import nl.imreboersma.volti.drive.DriveProblem
import nl.imreboersma.volti.drive.ImportProgress
import nl.imreboersma.volti.drive.ImportStep
import nl.imreboersma.volti.drive.Rejection
import nl.imreboersma.volti.drive.SyncState
import nl.imreboersma.volti.drive.downloadProblem
import nl.imreboersma.volti.setlist.Skip
import nl.imreboersma.volti.setlist.SkipReason
import nl.imreboersma.volti.setlist.skipReason
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.Locale

/** The sync line, import progress and Drive problems as the musician reads them, from strings.xml. */
@RunWith(AndroidJUnit4::class)
class SyncStatusTest {
    private val now = 10L * 24 * 60 * 60_000
    private fun before(minutes: Long) = now - minutes * 60_000

    private fun resources(locale: Locale): Resources {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val configuration = Configuration(context.resources.configuration).apply { setLocale(locale) }
        return context.createConfigurationContext(configuration).resources
    }

    private val res = resources(Locale.ENGLISH)

    @Test
    fun howLongAgo() {
        assertEquals("under a minute is just now", "Synced just now", synced(res, now - 30_000, now, sentence = false))
        assertEquals("a minute", "Synced 1 min ago", synced(res, before(1), now, sentence = false))
        assertEquals("still in minutes", "Synced 59 min ago", synced(res, before(59), now, sentence = false))
        assertEquals("an hour", "Synced 1 hour ago", synced(res, before(60), now, sentence = false))
        assertEquals("still in hours", "Synced 23 hours ago", synced(res, before(23 * 60 + 59), now, sentence = false))
        assertEquals("in days, as a sentence", "Synced 2 days ago.", synced(res, before(48 * 60), now, sentence = true))
        assertEquals(
            "ahead of the clock is just now",
            "Synced just now",
            synced(res, now + 5_000, now, sentence = false),
        ) // A clock that moved back.
    }

    @Test
    fun whatTheSyncLineSays() {
        assertEquals("never synced", "Not synced yet", syncText(res, SyncState.Idle, null, now))
        assertEquals("when it last synced", "Synced 5 min ago", syncText(res, SyncState.Idle, before(5), now))
        assertEquals(
            "which one it is downloading",
            "Downloading 3 of 10…",
            syncText(res, SyncState.Downloading(2, 10, now = "x"), null, now),
        )
        assertEquals("all done", "Up to date", syncText(res, SyncState.Done(stopped = false, failed = 0), now, now))
        assertEquals(
            "one part failed, tried next time",
            "Up to date. 1 part couldn't be downloaded; it is tried again next time",
            syncText(res, SyncState.Done(stopped = false, failed = 1), now, now),
        )
        assertEquals(
            "failed parts and a folder too big",
            "Up to date. 2 parts couldn't be downloaded; they are tried again next time. Stopped at 5,000 files and folders: the parts deepest in the folder are left out",
            syncText(res, SyncState.Done(stopped = true, failed = 2), now, now),
        )
        assertEquals(
            "a full device, said as such",
            "Up to date. Not enough free space to download 3 parts; they are tried again next time",
            syncText(res, SyncState.Done(stopped = false, failed = 3, noSpace = true), now, now),
        )
        assertEquals(
            "parts that wait for Wi-Fi (#122)",
            "Up to date. 2 parts wait for Wi-Fi",
            syncText(res, SyncState.Done(stopped = false, failed = 0, waiting = 2), now, now),
        )
    }

    @Test
    fun checkedButNotStartedSaysWhatIsToCome() {
        val planned = SyncState.Downloading(0, 1300, now = null, waiting = setOf("a"))
        assertEquals("how many are to come", "1,300 to download", syncText(res, planned, null, 0))
    }

    @Test
    fun offlineItSaysHowOldTheCopyIs() {
        val offline = SyncState.Failed(DriveProblem.Unreachable)
        assertEquals(
            "offline, how old my copy is",
            "Couldn't reach Google Drive. Synced 2 hours ago.",
            syncText(res, offline, before(120), now),
        )
        assertEquals(
            "offline, with nothing yet",
            "Couldn't reach Google Drive. Nothing synced yet.",
            syncText(res, offline, null, now),
        )
    }

    @Test
    fun aLongImportSaysHowFarItIsWithThousandsSeparated() {
        assertEquals(
            "how far the copying is",
            "Copying 12 of 1,300…",
            importProgressText(res, ImportProgress(ImportStep.Copying, 11, 1300)),
        )
        assertEquals(
            "how far the import is",
            "Importing 1 of 3…",
            importProgressText(res, ImportProgress(ImportStep.Importing, 0, 3)),
        )
        assertEquals(
            "copying, the count not known yet",
            "Copying…",
            importProgressText(res, ImportProgress(ImportStep.Copying, 0, 0)),
        )
        assertEquals(
            "importing, the count not known yet",
            "Importing…",
            importProgressText(res, ImportProgress(ImportStep.Importing, 0, 0)),
        )
    }

    @Test
    fun numbersAreWrittenAsTheLanguageWritesThem() {
        assertEquals("English thousands", "5,000", count(res, 5000))
        assertEquals("Dutch thousands", "5.000", count(resources(Locale.forLanguageTag("nl")), 5000))
    }

    @Test
    fun eachDriveProblemHasOneWordingAndAnErrorCodeSaysWhatToDo() {
        assertEquals(
            "signed out, in the sync line",
            "Signed out of Google Drive.",
            syncProblemText(res, DriveProblem.SignedOut),
        )
        assertEquals(
            "signed out, on a part",
            "Signed out of Google Drive.",
            fileProblemText(res, DriveProblem.SignedOut),
        )
        val error = "Google Drive answered with an error (503). Try again later."
        assertEquals("an error code, in the sync line", error, syncProblemText(res, DriveProblem.DriveError(503)))
        assertEquals("an error code, on a part", error, fileProblemText(res, DriveProblem.DriveError(503)))
    }

    @Test
    fun aSkippedPieceSaysWhichThenWhy() {
        assertEquals(
            "a named piece, then why",
            "Farandole skipped. Downloading it took too long.",
            skippedText(res, Skip("Farandole", SkipReason.TooSlow)),
        )
        assertEquals(
            "an unnamed piece, then why",
            "A piece skipped. Google Drive answered with an error (503).",
            skippedText(res, Skip(null, SkipReason.DriveError, 503)),
        )
    }

    @Test
    fun eachDeviceHasItsOwnPhrase() {
        val full = listOf("a.pdf" to Rejection.NoSpace)
        assertEquals(
            "on a tablet",
            "a.pdf wasn't imported: there isn't enough space on this tablet.",
            notImportedText(res, full, Device.Tablet),
        )
        assertEquals(
            "on another device",
            "a.pdf wasn't imported: there isn't enough space on this device.",
            notImportedText(res, full, Device.Other),
        )
    }

    @Test
    fun aFullDeviceIsSaidOnceForManyPdfs() {
        val problems = listOf("a.pdf" to Rejection.NotAPdf) + (1..53).map { "$it.pdf" to Rejection.NoSpace }
        assertEquals(
            "the full phone said once",
            "a.pdf wasn't imported: it isn't a PDF.\n53 PDFs weren't imported: there isn't enough space on this phone.",
            notImportedText(res, problems, Device.Phone),
        )
        assertEquals(
            "the full tablet in Dutch",
            "53 pdf's zijn niet geïmporteerd: er is niet genoeg ruimte op deze tablet.",
            notImportedText(resources(Locale.forLanguageTag("nl")), problems.drop(1), Device.Tablet),
        )
    }

    @Test
    fun everyDriveProblemIsWordedForASyncAndForAFile() {
        val sync = mapOf(
            DriveProblem.Unreachable to "Couldn't reach Google Drive.",
            DriveProblem.SignedOut to "Signed out of Google Drive.",
            DriveProblem.NotShared to "This Google account can't see that folder. Is it shared with you?",
            DriveProblem.NotAFolder to "The link is to a file, not a folder.",
            DriveProblem.DriveError(500) to "Google Drive answered with an error (500). Try again later.",
            DriveProblem.FileGone to "This part isn't in Google Drive any more.",
            DriveProblem.ImportGone to "This imported part is gone. Import it again.",
            DriveProblem.WaitsForWifi to "This part waits for Wi-Fi. Tap it again to download it now on mobile data.",
        )
        sync.forEach { (problem, text) -> assertEquals("sync: $problem", text, syncProblemText(res, problem)) }
        val file = sync + mapOf(DriveProblem.Unreachable to "Couldn't reach Google Drive to download this part.")
        file.forEach { (problem, text) -> assertEquals("file: $problem", text, fileProblemText(res, problem)) }
    }

    /** A download that the device refused shows as such, not as no connection. */
    @Test
    fun aRefusedDownloadIsSaidForWhatItIs() {
        assertEquals(DriveProblem.Unreachable, downloadProblem(IOException("offline")))
        val said = mapOf(
            Rejection.NoSpace to "Not enough free space to download this part. Free up space and try again.",
            Rejection.TooLarge to "This part is larger than 200 MB, too large to download.",
            Rejection.NotAPdf to "This part isn't a PDF.",
            Rejection.WrongChecksum to "This part arrived damaged. Try again.",
            Rejection.Unreadable to "This part arrived damaged. Try again.",
        )
        said.forEach { (why, text) ->
            val problem = downloadProblem(DownloadRejected(why, "refused"))
            assertEquals("$why", text, fileProblemText(res, problem))
        }
        assertEquals(
            "in a setlist",
            "Farandole skipped. It couldn't be downloaded: not enough free space.",
            skippedText(
                res,
                Skip("Farandole", downloadProblem(DownloadRejected(Rejection.NoSpace, "full")).skipReason().first),
            ),
        )
    }

    @Test
    fun everyRejectionIsWorded() {
        Rejection.entries.forEach { why ->
            val expected = when (why) {
                Rejection.TooLarge -> "a.pdf wasn't imported: it's larger than 200 MB."
                Rejection.NotAPdf, Rejection.WrongChecksum -> "a.pdf wasn't imported: it isn't a PDF."
                Rejection.NoSpace -> "a.pdf wasn't imported: there isn't enough space on this tablet."
                Rejection.Unreadable -> "a.pdf wasn't imported: it couldn't be read."
            }
            assertEquals("$why", expected, notImportedText(res, listOf("a.pdf" to why), Device.Tablet))
        }
    }

    @Test
    fun everySkippedPieceSaysWhy() {
        SkipReason.entries.forEach { why ->
            val expected = when (why) {
                SkipReason.Unreachable -> "It couldn't be downloaded: no connection to Google Drive."
                SkipReason.SignedOut -> "It couldn't be downloaded: signed out of Google Drive."
                SkipReason.Gone -> "It isn't in Google Drive any more."
                SkipReason.ImportGone -> "Its imported part is gone."
                SkipReason.DriveError -> "Google Drive answered with an error (503)."
                SkipReason.NotDownloaded -> "It couldn't be downloaded."
                SkipReason.TooSlow -> "Downloading it took too long."
                SkipReason.NotOpened -> "It couldn't be opened."
                SkipReason.NoSpace -> "It couldn't be downloaded: not enough free space."
                SkipReason.WaitsForWifi -> "It waits for Wi-Fi."
                SkipReason.NoPart -> "You have no part for it."
            }
            assertEquals("$why", "Farandole skipped. $expected", skippedText(res, Skip("Farandole", why, 503)))
        }
    }

    @Test
    fun everyReaderAndMarkProblemIsWorded() {
        ReaderState.Problem.entries.forEach { problem ->
            val expected = when (problem) {
                ReaderState.Problem.PasswordProtected -> "This PDF is password-protected."

                ReaderState.Problem.TooSlow ->
                    "This part takes too long to open. If other parts stay blank too, close and reopen Volti."

                ReaderState.Problem.Unreadable -> "Can't open this part."
            }
            assertEquals("$problem", expected, readerProblemText(res, problem))
        }
        MarkProblem.entries.forEach { problem ->
            val expected = when (problem) {
                MarkProblem.Full ->
                    "Can't save your marks: this tablet is full. Free up space, or the marks you make now are gone " +
                        "when the part closes."

                MarkProblem.Unwritable -> "Can't save your marks. The marks you make now are gone when the part closes."
            }
            assertEquals("$problem", expected, markProblemText(res, problem, Device.Tablet))
        }
        assertEquals(
            "a full phone in Dutch",
            "Kan je aantekeningen niet opslaan: deze telefoon is vol. Maak ruimte vrij, anders zijn de aantekeningen " +
                "die je nu maakt weg als de partij sluit.",
            markProblemText(resources(Locale.forLanguageTag("nl")), MarkProblem.Full, Device.Phone),
        )
    }

    @Test
    fun deletingAnImportSaysItGoesForGoodOnEachDevice() {
        assertEquals(
            "gone for good from this phone",
            "The part is deleted from this phone, and taken out of every setlist it is in. Your marks on it are " +
                "deleted too. To use it again, import it again.",
            deleteImportedText(res, Device.Phone),
        )
    }

    @Test
    fun removingAnEnsembleSaysWhatComesBackWithItsFolderAndWhatGoes() {
        val drive = "Its parts and which of them are yours are deleted from this tablet. The folder in Google Drive " +
            "stays as it is. Your marks, names and places in setlists of its parts from Drive stay too: add the " +
            "folder again and they come back."
        val imports = "Parts you imported are deleted from this tablet, with your marks on them, and taken out of " +
            "setlists. To use them again, import them again."
        assertEquals(
            "a folder only",
            drive,
            removeEnsembleText(res, hasFolder = true, hasImports = false, Device.Tablet),
        )
        assertEquals(
            "a folder and imports",
            "$drive\n\n$imports",
            removeEnsembleText(res, hasFolder = true, hasImports = true, Device.Tablet),
        )
        assertEquals(
            "imports only",
            imports,
            removeEnsembleText(res, hasFolder = false, hasImports = true, Device.Tablet),
        )
    }
}
