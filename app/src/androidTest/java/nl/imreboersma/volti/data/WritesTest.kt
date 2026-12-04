package nl.imreboersma.volti.data

import android.database.sqlite.SQLiteFullException
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** A full device: what I change isn't saved, and Volti goes on rather than crashing. */
@RunWith(AndroidJUnit4::class)
class WritesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun aChangeThatCantBeSavedIsNoCrash() = runBlocking {
        Writes.launch { throw SQLiteFullException("full") }
        assertNull(
            "a result that couldn't be saved",
            Writes.async<Int> { throw SQLiteFullException("full") }.savedOrNull(),
        )
        assertEquals("the next change is saved", 42, Writes.async { 42 }.savedOrNull())
    }

    @Test
    fun corruptSettingsStartOver() = runBlocking {
        val file = tmp.newFile("settings.preferences_pb").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = PreferenceDataStoreFactory.create(corruptionHandler = settingsCorrupted, scope = scope) { file }
            assertTrue("read as empty", store.data.first().asMap().isEmpty())
        } finally {
            scope.cancel()
        }
    }
}
