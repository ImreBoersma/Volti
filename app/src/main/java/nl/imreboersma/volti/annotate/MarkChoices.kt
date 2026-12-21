package nl.imreboersma.volti.annotate

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import nl.imreboersma.volti.data.Choice
import nl.imreboersma.volti.data.choicesOf
import nl.imreboersma.volti.data.dataStore
import nl.imreboersma.volti.data.shownItems
import nl.imreboersma.volti.data.stored

internal val PEN_COLORS = stringPreferencesKey("pen_colors")
internal val STAMPS = stringPreferencesKey("stamps")

/** The symbols to stamp, and the jump, in Volti's order. */
val STAMP_TOOLS: List<Tool> = Symbol.entries.map { Tool.Stamp(it) } + Tool.Jump

/** How a symbol or the jump is stored: the name of the symbol, or Jump. */
fun stampName(tool: Tool) = (tool as? Tool.Stamp)?.symbol?.name ?: "Jump"

/**
 * The pen colours and the symbols that the toolbar shows, in my order (#120). I pick from few. A mark in a colour that
 * I hid keeps its colour: a mark stores it as ARGB.
 */
data class MarkChoices(val colors: List<Choice<PenColor>>, val stamps: List<Choice<Tool>>) {
    companion object {
        fun of(colors: String?, stamps: String?) = MarkChoices(colorsOf(colors), stampsOf(stamps))
    }
}

fun colorsOf(stored: String?) = choicesOf(stored, PenColor.entries) { it.name }.atLeastOne()

fun stampsOf(stored: String?) = choicesOf(stored, STAMP_TOOLS, ::stampName).atLeastOne()

/** I keep at least one. A stored text without one (a broken backup) shows them all. */
private fun <T> List<Choice<T>>.atLeastOne() = if (any { it.shown }) this else map { it.copy(shown = true) }

/** The colours and symbols that the toolbar shows. Stored next to the pen colour, in the same DataStore. */
class MarkChoicesStore(context: Context) {
    private val store = context.applicationContext.dataStore

    val choices: Flow<MarkChoices> = store.data.map { MarkChoices.of(it[PEN_COLORS], it[STAMPS]) }

    /** A change to the colours as they are stored now. A change that hides the last one is not made. */
    suspend fun changeColors(change: (List<Choice<PenColor>>) -> List<Choice<PenColor>>) {
        store.edit { prefs ->
            val now = colorsOf(prefs[PEN_COLORS])
            prefs[PEN_COLORS] = change(now).kept(now).stored { it.name }
        }
    }

    /** A change to the symbols as they are stored now. A change that hides the last one is not made. */
    suspend fun changeStamps(change: (List<Choice<Tool>>) -> List<Choice<Tool>>) {
        store.edit { prefs ->
            val now = stampsOf(prefs[STAMPS])
            prefs[STAMPS] = change(now).kept(now).stored(::stampName)
        }
    }

    private fun <T> List<Choice<T>>.kept(before: List<Choice<T>>) = takeIf { it.shownItems().isNotEmpty() } ?: before
}
