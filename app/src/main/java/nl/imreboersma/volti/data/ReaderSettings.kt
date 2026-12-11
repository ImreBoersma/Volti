package nl.imreboersma.volti.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class ReaderSettings(
    val cropMargins: Boolean = true,
    val halfPageTurns: Boolean = false,
    /** Two pages side by side when the tablet is on its side: fewer turns. */
    val twoPages: Boolean = true,
    /** How Rename names a part from its first page. */
    val nameFormat: NameFormat = NameFormat.COMPOSER_TITLE_PART,
    /** The score in cream on black, for a dark stage (#117). */
    val inverted: Boolean = false,
)

internal val CROP_MARGINS = booleanPreferencesKey("crop_margins")
internal val HALF_PAGE_TURNS = booleanPreferencesKey("half_page_turns")
internal val TWO_PAGES = booleanPreferencesKey("two_pages")
internal val NAME_FORMAT = stringPreferencesKey("name_format")
internal val INVERTED = booleanPreferencesKey("inverted_score")

/** How the reader shows a score. Stored next to the folder, in the same DataStore. */
class ReaderSettingsStore(context: Context) {
    private val store = context.applicationContext.dataStore

    val settings: Flow<ReaderSettings> = store.data.map {
        ReaderSettings(
            cropMargins = it[CROP_MARGINS] ?: ReaderSettings().cropMargins,
            halfPageTurns = it[HALF_PAGE_TURNS] ?: ReaderSettings().halfPageTurns,
            twoPages = it[TWO_PAGES] ?: ReaderSettings().twoPages,
            nameFormat = NameFormat.of(it[NAME_FORMAT]),
            inverted = it[INVERTED] ?: ReaderSettings().inverted,
        )
    }

    suspend fun setCropMargins(on: Boolean) {
        store.edit { it[CROP_MARGINS] = on }
    }

    suspend fun setHalfPageTurns(on: Boolean) {
        store.edit { it[HALF_PAGE_TURNS] = on }
    }

    suspend fun setTwoPages(on: Boolean) {
        store.edit { it[TWO_PAGES] = on }
    }

    suspend fun setInverted(on: Boolean) {
        store.edit { it[INVERTED] = on }
    }

    suspend fun setNameFormat(format: NameFormat) {
        store.edit { it[NAME_FORMAT] = format.name }
    }
}
