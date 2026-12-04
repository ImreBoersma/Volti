package nl.imreboersma.volti.drive

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.VoltiDatabase
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** I remove an ensemble while the sync checks another: the other doesn't say "Checking…" with nothing running. */
@RunWith(AndroidJUnit4::class)
class SyncerRemoveTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun removingAnEnsembleSettlesTheOthers() = runBlocking {
        val syncer = Syncer.get(context)
        val db = VoltiDatabase.get(context)
        val gone = db.ensembles().add(Ensemble(name = "Remove test", instrument = "Horn", folderId = "fRemoveTest"))
        val other = -1L // No ensemble: only its state, as if the sync were checking it.
        withContext(Dispatchers.Main) { syncer.set(other, SyncState.Listing) }
        try {
            syncer.remove(db.ensembles().get(gone)!!)
            assertEquals("nothing checks it any more", SyncState.Idle, syncer.states.value[other])
        } finally {
            withContext(Dispatchers.Main) { syncer.set(other, SyncState.Idle) }
        }
    }
}
