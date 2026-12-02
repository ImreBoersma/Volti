package nl.imreboersma.volti.ui

import nl.imreboersma.volti.drive.SyncState
import nl.imreboersma.volti.ui.components.Download
import nl.imreboersma.volti.ui.components.downloadOf
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadStateTest {
    private val sync = SyncState.Downloading(done = 1, total = 3, now = "b", waiting = setOf("c"))

    @Test
    fun theSheetDownloadingNowAndTheOnesStillToComeShowIt() {
        assertEquals("the one downloading now", Download.Now, downloadOf("b", sync, setOf("b")))
        assertEquals("one still to come", Download.Waiting, downloadOf("c", sync, emptySet()))
        assertEquals(
            "one not downloading",
            null,
            downloadOf("a", sync, emptySet()),
        ) // Done already, or never in this sync.
    }

    @Test
    fun aSheetDownloadingForAnyReasonIsDownloadingNowWhateverTheSyncDoes() {
        assertEquals("downloading, though the sync waits for it", Download.Now, downloadOf("c", sync, setOf("c")))
        assertEquals("downloading while the sync lists", Download.Now, downloadOf("x", SyncState.Listing, setOf("x")))
        assertEquals("nothing while the sync lists", null, downloadOf("x", SyncState.Listing, emptySet()))
    }
}
