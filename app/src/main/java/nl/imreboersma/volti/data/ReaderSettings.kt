package nl.imreboersma.volti.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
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
    /** Parts download only on a network that does not cost data (#122). */
    val wifiOnly: Boolean = false,

    /** Where a tap on the score turns the page (#121). */
    val tapTurns: TapTurns = TapTurns.HALVES,
    /** The time and the battery, small at the top of the reader: the system bars are hidden on stage (#107). */
    val timeAndBattery: Boolean = true,
    /** The parts that I read line by line, by their score key (M19). */
    val linesViewScores: Set<String> = emptySet(),
)

/** Where a tap of a finger on the score turns the page. A swipe and the pedal always turn. */
enum class TapTurns {
    /** A tap on the left half turns back, on the right half forward. */
    HALVES,

    /** Only a tap near the left or the right edge: a stray tap on the notes, or a hand that holds the tablet, does not. */
    EDGES,

    /** No tap turns. */
    OFF,
    ;

    companion object {
        /** An unknown name, from a newer Volti or a broken backup, is the halves. */
        fun of(stored: String?): TapTurns = entries.firstOrNull { it.name == stored } ?: HALVES
    }
}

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
        /** The stored tools, as "PEN,-TEXT,…" (see [choicesOf]). */
        fun of(stored: String?): List<ToolChoice> = choicesOf(stored, entries) { it.name }
    }
}

/** One of a set that I show or hide, and put in my order: the tools (#119), the pen colours and the symbols (#120). */
data class Choice<T>(val item: T, val shown: Boolean = true)

typealias ToolChoice = Choice<ToolbarTool>

/**
 * The stored choices, as "A,-B,…": my order, with a minus in front of a hidden one. A name that this Volti does not
 * know is left out. One of [all] that the text does not have, new in a newer Volti, shows at the end.
 */
fun <T> choicesOf(stored: String?, all: List<T>, name: (T) -> String): List<Choice<T>> {
    val read = stored.orEmpty().split(',').mapNotNull { text ->
        all.firstOrNull { name(it) == text.removePrefix("-") }?.let { Choice<T>(it, !text.startsWith("-")) }
    }.distinctBy { it.item }
    return read + all.filter { item -> read.none { it.item == item } }.map { Choice<T>(it) }
}

/** As [choicesOf] reads it. */
fun <T> List<Choice<T>>.stored(name: (T) -> String) = joinToString(",") { (if (it.shown) "" else "-") + name(it.item) }

fun List<ToolChoice>.stored() = stored { it.name }

/** The ones that show, in my order. */
fun <T> List<Choice<T>>.shownItems() = filter { it.shown }.map { it.item }

/** [item] one place up ([by] -1) or down ([by] 1). At the first or the last place, it stays. */
fun <T> List<Choice<T>>.moved(item: T, by: Int): List<Choice<T>> {
    val index = indexOfFirst { it.item == item }
    if (index < 0 || index + by !in indices) return this
    return toMutableList().apply { add(index + by, removeAt(index)) }
}

/** In [order], as I dropped them after a drag. One that is not in it stays at the end. */
fun <T> List<Choice<T>>.inOrder(order: List<T>) =
    sortedBy { choice -> order.indexOf(choice.item).takeIf { it >= 0 } ?: Int.MAX_VALUE }

/** [item] shown or hidden. */
fun <T> List<Choice<T>>.shown(item: T, shown: Boolean) = map { if (it.item == item) it.copy(shown = shown) else it }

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

internal val LINES_VIEW_SCORES = stringSetPreferencesKey("lines_view_scores")
internal val CROP_MARGINS = booleanPreferencesKey("crop_margins")
internal val HALF_PAGE_TURNS = booleanPreferencesKey("half_page_turns")
internal val TWO_PAGES = booleanPreferencesKey("two_pages")
internal val NAME_FORMAT = stringPreferencesKey("name_format")
internal val INVERTED = booleanPreferencesKey("inverted_score")
internal val TOOLBAR_PLACE = stringPreferencesKey("toolbar_place")
internal val TOOLBAR_TOOLS = stringPreferencesKey("toolbar_tools")
internal val TAP_TURNS = stringPreferencesKey("tap_turns")
internal val WIFI_ONLY = booleanPreferencesKey("wifi_only")
internal val TIME_AND_BATTERY = booleanPreferencesKey("time_and_battery")

/** How the reader shows a score. Stored next to the folder, in the same DataStore. */
class ReaderSettingsStore(context: Context) {
    internal val store = context.applicationContext.dataStore

    val settings: Flow<ReaderSettings> = store.data.map {
        ReaderSettings(
            cropMargins = it[CROP_MARGINS] ?: ReaderSettings().cropMargins,
            halfPageTurns = it[HALF_PAGE_TURNS] ?: ReaderSettings().halfPageTurns,
            twoPages = it[TWO_PAGES] ?: ReaderSettings().twoPages,
            nameFormat = NameFormat.of(it[NAME_FORMAT]),
            inverted = it[INVERTED] ?: ReaderSettings().inverted,
            toolbarPlace = ToolbarPlace.of(it[TOOLBAR_PLACE]),
            toolbarTools = ToolbarTool.of(it[TOOLBAR_TOOLS]),
            tapTurns = TapTurns.of(it[TAP_TURNS]),
            wifiOnly = it[WIFI_ONLY] ?: ReaderSettings().wifiOnly,
            timeAndBattery = it[TIME_AND_BATTERY] ?: ReaderSettings().timeAndBattery,
            linesViewScores = it[LINES_VIEW_SCORES].orEmpty(),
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

    suspend fun setWifiOnly(on: Boolean) {
        store.edit { it[WIFI_ONLY] = on }
    }

    suspend fun setTimeAndBattery(on: Boolean) {
        store.edit { it[TIME_AND_BATTERY] = on }
    }

    suspend fun setTapTurns(taps: TapTurns) {
        store.edit { it[TAP_TURNS] = taps.name }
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

/** Whether this part shows line by line. */
suspend fun ReaderSettingsStore.setLinesView(scoreKey: String, on: Boolean) {
    store.edit {
        val keys = it[LINES_VIEW_SCORES].orEmpty()
        it[LINES_VIEW_SCORES] = if (on) keys + scoreKey else keys - scoreKey
    }
}
