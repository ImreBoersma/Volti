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
    /** Where the toolbar is while I annotate (#118). */
    val toolbarPlace: ToolbarPlace = ToolbarPlace.BOTTOM,
)

/** The edge of the screen where the annotation toolbar is: my hand or my bow does not cover the music there. */
enum class ToolbarPlace {
    BOTTOM,
    LEFT,
    RIGHT,
    ;

    companion object {
        /** The stored place. An unknown name, from a newer Volti or a broken backup, is the bottom. */
        fun of(stored: String?): ToolbarPlace = entries.firstOrNull { it.name == stored } ?: BOTTOM
    }
}

internal val CROP_MARGINS = booleanPreferencesKey("crop_margins")
internal val HALF_PAGE_TURNS = booleanPreferencesKey("half_page_turns")
internal val TWO_PAGES = booleanPreferencesKey("two_pages")
internal val NAME_FORMAT = stringPreferencesKey("name_format")
internal val INVERTED = booleanPreferencesKey("inverted_score")
internal val TOOLBAR_PLACE = stringPreferencesKey("toolbar_place")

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
            toolbarPlace = ToolbarPlace.of(it[TOOLBAR_PLACE]),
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

    suspend fun setToolbarPlace(place: ToolbarPlace) {
        store.edit { it[TOOLBAR_PLACE] = place.name }
    }

    suspend fun setInverted(on: Boolean) {
        store.edit { it[INVERTED] = on }
    }

    suspend fun setNameFormat(format: NameFormat) {
        store.edit { it[NAME_FORMAT] = format.name }
    }
}
