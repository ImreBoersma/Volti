package nl.imreboersma.volti.drive

import nl.imreboersma.volti.db.EnsembleFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class LocalCopyTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val v1 = "1".repeat(32)
    private val v2 = "2".repeat(32)
    private val v3 = "3".repeat(32)

    private fun found(id: String, md5: String?, name: String = "$id.pdf", folders: List<String> = emptyList()) =
        DriveEntry(DriveFile(id, name, PDF_TYPE, md5, "100"), folders)

    private fun row(id: String, md5: String, local: String? = md5, seen: String? = null, removed: Boolean = false) =
        EnsembleFile(1, id, null, "$id.pdf", emptyList(), md5, 100, local, seen, removed)

    /** After a power cut, the row can say that the file is here when it is not. Volti downloads it again. */
    @Test
    fun aPartWhoseFileIsGoneIsDownloadedAgain() {
        val here = row("a", v2, seen = v2)
        assertFalse("here: nothing to do", here.toDownload(here = true))
        assertTrue("its file gone", here.toDownload(here = false))
        assertFalse("not mine, never opened", row("b", v2, local = null).toDownload(here = false))
        assertFalse("an import: Drive doesn't have it", here.copy(imported = true).toDownload(here = false))
        assertFalse("too large: refused at every sync", here.copy(size = MAX_PDF_BYTES + 1).toDownload(here = false))
    }

    @Test
    fun anImportedFileIsLeftExactlyAsItIs() {
        val imported = row("mine", v3).copy(imported = true, folders = listOf("Emailed"))
        // Not in Drive, and Drive has nothing with its id. It stays, and it does not show as removed.
        val rows = reconcile(1, listOf(imported, row("a", v1)), listOf(found("a", v2)))
        assertEquals("my import, untouched", listOf(imported), rows.filter { it.imported })
        assertEquals("Drive's file, still there", listOf("a"), rows.filter { !it.imported }.map { it.fileId })
    }

    @Test
    fun anImportIsStoredByItsMd5AndTheSamePdfOnce() {
        val store = PdfStore(tmp.newFolder("store")) { Long.MAX_VALUE }
        val pdf = "%PDF-1.4 imported".toByteArray()
        val (copy, md5) = store.receive(pdf.inputStream())
        assertEquals("named by its md5", md5(pdf), md5)
        assertFalse("copied outside the store", store.has(md5))
        store.keep(copy, md5)
        assertTrue("in the store once kept", store.has(md5))
        val (again, sameMd5) = store.receive(pdf.inputStream()) // Again: the same file, nothing left behind.
        store.keep(again, sameMd5)
        assertEquals("the same PDF stored once", listOf("$md5.pdf"), tmp.root.resolve("store").list()!!.toList())
        assertTrue("nothing left behind", tmp.root.resolve("store-incoming").list()!!.isEmpty())
    }

    @Test
    fun aSmallPdfFitsOnAnAlmostFullDeviceButNotOnAFullOne() {
        val pdf = "%PDF-1.4 small".toByteArray()
        val mb = 1024L * 1024
        PdfStore(tmp.newFolder("almost")) { 453 * mb }.receive(pdf.inputStream()) // As on the comparison's emulator.
        try {
            PdfStore(tmp.newFolder("full")) { 99 * mb }.receive(pdf.inputStream())
            fail("imported")
        } catch (e: DownloadRejected) {
            assertEquals("no space on a full device", Rejection.NoSpace, e.reason)
        }
    }

    @Test
    fun aCopyStopsBeforeItEatsIntoTheSpaceKeptFree() {
        val pdf = "%PDF-1.4 ${"x".repeat(100)}".toByteArray()
        val dir = tmp.newFolder("tight")
        try {
            PdfStore(dir) { KEEP_FREE_BYTES + 50 }.receive(pdf.inputStream())
            fail("imported")
        } catch (e: DownloadRejected) {
            assertEquals("an import stops short of the space kept free", Rejection.NoSpace, e.reason)
        }
        assertTrue("nothing left half", tmp.root.resolve("tight-incoming").list()!!.isEmpty())
        try {
            PdfStore(tmp.newFolder("tightDrive")) { KEEP_FREE_BYTES + 50 }
                .download(md5(pdf), size = 0, input = pdf.inputStream()) // Drive did not say its size.
            fail("downloaded")
        } catch (e: DownloadRejected) {
            assertEquals("a download of unknown size stops short too", Rejection.NoSpace, e.reason)
        }
        PdfStore(tmp.newFolder("roomy")) { KEEP_FREE_BYTES + 500 }.receive(pdf.inputStream())
    }

    /** Drive says the size of a part. Volti does not fetch a too large part at every sync, only to discard it. */
    @Test
    fun aPartTooLargeIsRefusedBeforeItIsRead() {
        val read = object : java.io.InputStream() {
            override fun read(): Int = throw AssertionError("read a part too large to keep")
        }
        try {
            PdfStore(tmp.newFolder("large")) { Long.MAX_VALUE }.download("a".repeat(32), MAX_PDF_BYTES + 1, read)
            fail("downloaded")
        } catch (e: DownloadRejected) {
            assertEquals(Rejection.TooLarge, e.reason)
        }
    }

    @Test
    fun twoDownloadsAtOnceKeepTheSpaceFreeTogether() {
        // 220 MB free: a 60 MB part and a 70 MB score each fit alone, but together they would leave 90 MB.
        val store = PdfStore(tmp.newFolder("both")) { 220 * BYTES_PER_MB }
        val pdf = "%PDF-1.4 part".toByteArray()
        var second: Rejection? = null
        store.download(md5(pdf), 60 * BYTES_PER_MB, pdf.inputStream()) {
            if (second == null) {
                second = try {
                    store.download(v1, 70 * BYTES_PER_MB, ByteArray(0).inputStream())
                    Rejection.TooLarge // Not refused: anything but NoSpace fails the test.
                } catch (e: DownloadRejected) {
                    e.reason
                }
            }
        }
        assertEquals("the second download counts the first one's space", Rejection.NoSpace, second)
        val score = "%PDF-1.4 score".toByteArray()
        store.download(md5(score), 70 * BYTES_PER_MB, score.inputStream()) // The first one is done: room again.
    }

    @Test
    fun onlyCopiesLeftOverFromBeforeAreCleared() {
        val store = PdfStore(tmp.newFolder("left")) { Long.MAX_VALUE }
        val old = store.incoming("old.tmp").apply {
            writeText("never imported")
            setLastModified(1_000)
        }
        val new = store.incoming("new.tmp").apply { writeText("being imported now") }
        store.clearIncoming(olderThan = 2_000)
        assertFalse("the old copy stayed", old.exists())
        assertTrue("an import in progress lost its copy", new.exists())
    }

    @Test
    fun anImportThatIsNoPdfIsRejected() {
        val dir = tmp.newFolder("rejected")
        try {
            PdfStore(dir) { Long.MAX_VALUE }.receive("<html>not a score</html>".toByteArray().inputStream())
            fail("imported")
        } catch (e: DownloadRejected) {
            assertEquals("rejected as no PDF", Rejection.NotAPdf, e.reason)
        }
        assertTrue("nothing left of it", tmp.root.resolve("rejected-incoming").list()!!.isEmpty())
    }

    @Test
    fun aBatchReadsBackAsItWasWrittenWhateverTheNamesHoldIn() {
        val received = Received(
            "batch-1",
            listOf(
                Incoming("Kerst | Hoorn 1.pdf", "a.tmp", v1, listOf("Bach | Suites", "Two\nlines")),
                Incoming("Solo.pdf", "b.tmp", v2),
            ),
            listOf("Notes.txt" to Rejection.NotAPdf),
            oldFolder = true,
        )
        assertEquals(
            "the batch as it was written",
            received,
            kotlinx.serialization.json.Json.decodeFromString<Received>(
                kotlinx.serialization.json.Json.encodeToString(received),
            ),
        )
    }

    @Test
    fun aSecondFileOfTheSameNameGetsANumber() {
        assertEquals("a free name kept", "Part.pdf", freeName("Part.pdf", setOf("Other.pdf")))
        assertEquals("the second gets a 2", "Part (2).pdf", freeName("Part.pdf", setOf("Part.pdf")))
        assertEquals("the third gets a 3", "Part (3).pdf", freeName("Part.pdf", setOf("Part.pdf", "Part (2).pdf")))
        assertEquals("a name without extension numbered too", "README (2)", freeName("README", setOf("README")))
    }

    @Test
    fun aNewPdfIsAddedNotYetDownloaded() {
        val rows = reconcile(1, emptyList(), listOf(found("a", v1, folders = listOf("Hoorn"))))
        assertEquals(
            "added, nothing downloaded yet",
            listOf(EnsembleFile(1, "a", null, "a.pdf", listOf("Hoorn"), v1, 100)),
            rows,
        )
    }

    @Test
    fun theFirstSyncFindsNothingNewLaterOnesDo() {
        assertNull("nothing new on the first sync", reconcile(1, emptyList(), listOf(found("a", v1))).single().addedAt)
        val later = reconcile(1, listOf(row("a", v1)), listOf(found("a", v2), found("b", v1)), addedAt = 500)
        assertEquals(
            "only the added one new",
            listOf("a" to null, "b" to 500L),
            later.map { it.fileId to it.addedAt },
        ) // A change is not new.
    }

    @Test
    fun aChangedPdfKeepsWhatIsOnTheTabletAndWhatISaw() {
        val rows = reconcile(1, listOf(row("a", v1, seen = v1)), listOf(found("a", v2)))
        assertEquals("Drive's new version", v2, rows.single().md5)
        assertEquals("the old one still on the tablet", v1, rows.single().localMd5) // Until the new one is downloaded.
        assertEquals("the version I saw", v1, rows.single().seenMd5)
        assertFalse("not changed yet", rows.single().changed) // Not yet. The new version is not here.
        assertTrue("changed once the new one is here", rows.single().copy(localMd5 = v2).changed)
    }

    @Test
    fun myNameStaysThroughARenameAndANewVersionInDrive() {
        val mine = row("a", v1).copy(displayName = "Bizet - Farandole - F Horn 1")
        val rows = reconcile(1, listOf(mine), listOf(found("a", v2, "Farandole (new).pdf")))
        assertEquals("my name kept", "Bizet - Farandole - F Horn 1", rows.single().displayName)
        assertEquals("Drive's new name", "Farandole (new).pdf", rows.single().name)
    }

    @Test
    fun renamesAndMovesFollowDrive() {
        val rows = reconcile(1, listOf(row("a", v1)), listOf(found("a", v1, "Hoorn 1.pdf", listOf("Hoorn"))))
        assertEquals("renamed as in Drive", "Hoorn 1.pdf", rows.single().name)
        assertEquals("moved as in Drive", listOf("Hoorn"), rows.single().folders)
        assertEquals("the copy on the tablet kept", v1, rows.single().localMd5)
    }

    @Test
    fun goneIsDroppedUnlessIOpenedIt() {
        val rows = reconcile(1, listOf(row("never", v1), row("played", v2, seen = v2)), emptyList())
        assertEquals("only the one I opened kept", listOf("played"), rows.map { it.fileId })
        assertTrue("marked removed", rows.single().removed)
        assertFalse(
            "back when Drive has it again",
            reconcile(1, rows, listOf(found("played", v2))).single().removed,
        ) // And it can come back.
    }

    @Test
    fun goneButMineIsKeptIfItIsHere() {
        val mine = row("part", v1).copy(mine = true, decided = true)
        val rows = reconcile(1, listOf(mine, row("never", v1, local = null).copy(mine = true)), emptyList())
        assertEquals(
            "only my part that is here kept",
            listOf("part"),
            rows.map { it.fileId },
        ) // One that never downloaded has nothing to play from.
        assertTrue("marked removed", rows.single().removed)
        assertTrue("still mine", rows.single().mine)
    }

    @Test
    fun whatIDecidedSurvivesASync() {
        val rows = reconcile(1, listOf(row("a", v1).copy(mine = false, decided = true)), listOf(found("a", v2)))
        assertTrue("what I decided kept", rows.single().decided)
    }

    @Test
    fun anIncompleteWalkDropsNothingItDidntReach() {
        val rows = reconcile(1, listOf(row("a", v1), row("b", v1)), listOf(found("a", v1)), complete = false)
        assertEquals("nothing removed", listOf("a" to false, "b" to false), rows.map { it.fileId to it.removed })
    }

    @Test
    fun noOrAMalformedChecksumIsLeftOutAndDuplicatesCountOnce() {
        val rows = reconcile(
            1,
            emptyList(),
            listOf(
                found("a", null),
                found("b", "../../evil"),
                found("c", v1, folders = listOf("x")),
                found("c", v1, folders = listOf("y")),
            ),
        )
        assertEquals("only the good one, once", listOf("c" to listOf("x")), rows.map { it.fileId to it.folders })
    }

    private fun md5(bytes: ByteArray) = MessageDigest.getInstance(
        "MD5",
    ).digest(bytes).joinToString("") { "%02x".format(it) }

    private val pdf = "%PDF-1.7\n...the rest of a score...".toByteArray()

    @Test
    fun aDownloadWaitsBesideTheStoreUntilTakenInSoACleanUpCantTakeIt() {
        val store = PdfStore(tmp.newFolder("drive")) { Long.MAX_VALUE }
        val copy = store.download(md5(pdf), pdf.size.toLong(), pdf.inputStream())
        assertFalse("not in the store yet", store.has(md5(pdf))) // Not in the store while it transfers,
        store.keepOnly(emptySet()) // so a clean-up in the meantime
        assertTrue("the download survived the clean-up", copy.exists()) // does not touch it.
        store.keep(copy, md5(pdf))
        assertTrue("in the store once taken in", store.has(md5(pdf)))
        assertEquals("the PDF as downloaded", pdf.toList(), store.fileFor(md5(pdf)).readBytes().toList())
    }

    private fun rejected(bytes: ByteArray, md5: String, limit: Long = MAX_PDF_BYTES): String {
        val target = File(tmp.root, "target.pdf")
        try {
            copyChecked(bytes.inputStream(), target, md5, limit)
            fail("accepted")
        } catch (e: DownloadRejected) {
            assertFalse("the partial file is gone", target.exists())
            return e.message!!
        }
        error("unreachable")
    }

    @Test
    fun whatIsntWhatDriveSaidIsRejected() {
        assertEquals("a wrong checksum", "Checksum doesn't match", rejected(pdf, v1))
        val html = "<html>Sign in</html>".toByteArray()
        assertEquals("a sign-in page", "Not a PDF", rejected(html, md5(html)))
        assertEquals("too large", "Larger than 0 MB", rejected(pdf, md5(pdf), limit = 10))
    }

    @Test
    fun aStoppedDownloadStopsAndLeavesNothing() {
        val target = File(tmp.root, "stopped.pdf")
        var reads = 0
        try {
            copyChecked(
                pdf.inputStream(),
                target,
                md5(pdf),
            ) { if (++reads > 0) throw java.util.concurrent.CancellationException() }
            fail("kept going")
        } catch (_: java.util.concurrent.CancellationException) {
        }
        assertFalse("nothing left of it", target.exists())
    }

    @Test
    fun theHeaderMayComeAfterSomeJunk() {
        val padded = ByteArray(500) { ' '.code.toByte() } + pdf
        copyChecked(padded.inputStream(), File(tmp.root, "ok.pdf"), md5(padded))
    }

    @Test
    fun cleanUpKeepsOnlyWhatIsInUse() {
        val dir = tmp.newFolder("drive")
        val store = PdfStore(dir) { Long.MAX_VALUE }
        listOf(v1, v2).forEach { store.fileFor(it).writeText("x") }
        File(dir, "download-abc.tmp").writeText("half")
        store.keepOnly(setOf(v2))
        assertEquals("only the one in use", listOf("$v2.pdf"), dir.list()!!.toList())
    }

    /** A share that Volti could not read copies nothing. Volti still writes its list of what it could not read. */
    @Test
    fun anImportsListCanBeWrittenBeforeAnythingWasCopied() {
        val store = PdfStore(tmp.newFolder("fresh")) { Long.MAX_VALUE }
        store.incoming("batch-1.tmp").writeText("{}")
        assertTrue("the list written", store.incoming("batch-1.tmp").isFile)
    }
}
