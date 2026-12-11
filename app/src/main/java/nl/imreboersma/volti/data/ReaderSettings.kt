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
    /** The tools of the toolbar in my order, each shown or hidden (#119). Done is not in it: it is always last. */
    val toolbarTools: List<ToolChoice> = ToolbarTool.of(null),
)

/** A tool of the annotation toolbar that I can hide and move (#119). */
enum class ToolbarTool {
    PEN,
    HIGHLIGHTER,
    TEXT,
    SYMBOLS,
    ERASER,
    UNDO,
    ;

    companion object {
        /**
         * The stored tools, as "PEN,-TEXT,…": my order, with a minus in front of a hidden tool. A name that this Volti
         * does not know is left out. A tool that the text does not have, new in a newer Volti, shows at the end.
         */
        fun of(stored: String?): List<ToolChoice> {
            val read = stored.orEmpty().split(',').mapNotNull { name ->
                entries.firstOrNull { it.name == name.removePrefix("-") }?.let { ToolChoice(it, !name.startsWith("-")) }
            }.distinctBy { it.tool }
            return read + entries.filter { tool -> read.none { it.tool == tool } }.map { ToolChoice(it) }
        }
    }
}

data class ToolChoice(val tool: ToolbarTool, val shown: Boolean = true)

/** As [ToolbarTool.of] reads it. */
fun List<ToolChoice>.stored() = joinToString(",") { (if (it.shown) "" else "-") + it.tool.name }

/** [tool] one place up ([by] -1) or down ([by] 1). At the first or the last place, it stays. */
fun List<ToolChoice>.moved(tool: ToolbarTool, by: Int): List<ToolChoice> {
    val index = indexOfFirst { it.tool == tool }
    if (index < 0 || index + by !in indices) return this
    return toMutableList().apply { add(index + by, removeAt(index)) }
}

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
internal val TOOLBAR_TOOLS = stringPreferencesKey("toolbar_tools")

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
            toolbarTools = ToolbarTool.of(it[TOOLBAR_TOOLS]),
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

    suspend fun setToolbarTools(tools: List<ToolChoice>) = changeToolbarTools { tools }

    /** A change to the tools as they are stored now, not as the screen showed them: two quick taps both count. */
    suspend fun changeToolbarTools(change: (List<ToolChoice>) -> List<ToolChoice>) {
        store.edit { it[TOOLBAR_TOOLS] = change(ToolbarTool.of(it[TOOLBAR_TOOLS])).stored() }
    }

    suspend fun setInverted(on: Boolean) {
        store.edit { it[INVERTED] = on }
    }

    suspend fun setNameFormat(format: NameFormat) {
        store.edit { it[NAME_FORMAT] = format.name }
    }
}
