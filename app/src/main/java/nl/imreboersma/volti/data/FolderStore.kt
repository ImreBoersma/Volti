package nl.imreboersma.volti.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import nl.imreboersma.volti.Diagnostics

/** Settings that Volti cannot read any more start again, so they do not stop Volti at every start. */
internal val settingsCorrupted = ReplaceFileCorruptionHandler { e ->
    Diagnostics.w("Settings unreadable, starting over", e)
    emptyPreferences()
}

internal val Context.dataStore by preferencesDataStore(name = "settings", corruptionHandler = settingsCorrupted)
internal val FOLDER_URI = stringPreferencesKey("folder_uri")

/** The one folder granted through the system picker, from when Volti read a folder in place (before milestone 6). */
class FolderStore(context: Context, private val store: DataStore<Preferences> = context.applicationContext.dataStore) {
    private val appContext = context.applicationContext

    /** The stored folder, or null if none is stored or its read grant is gone. */
    val folder: Flow<Uri?> = store.data
        .map { prefs -> prefs[FOLDER_URI]?.let(Uri::parse)?.takeIf(::canRead) }
        .flowOn(Dispatchers.IO)

    /**
     * Releases the folder: its grant and the stored address. Since milestone 6, Volti imports a folder and does not
     * read it in place. I granted this one before that.
     */
    suspend fun forget() = withContext(NonCancellable + Dispatchers.IO) {
        val resolver = appContext.contentResolver
        val stored = store.data.first()[FOLDER_URI]?.let(Uri::parse)
        // Only that folder's grant: nothing else of the app's is this one's to release.
        resolver.persistedUriPermissions.filter { it.uri == stored }.forEach {
            resolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        store.edit { it.remove(FOLDER_URI) }
    }

    private fun canRead(uri: Uri): Boolean =
        appContext.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
}
