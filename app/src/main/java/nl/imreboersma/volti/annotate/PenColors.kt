package nl.imreboersma.volti.annotate

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.VoltiColour
import nl.imreboersma.volti.data.dataStore
import nl.imreboersma.volti.data.notSaved

/**
 * The colours of the pen, from the one list of Volti, each with a name for TalkBack (android.md: colour is never the
 * only signal). Each is dark enough to read on white paper and on a cream scan. A mark stores its colour as ARGB. Thus
 * a colour that is later removed from this list still draws as it was, and the value of a colour never changes.
 */
enum class PenColor(val colour: VoltiColour) {
    Black(VoltiColour.Black),
    Red(VoltiColour.Red),
    Blue(VoltiColour.Blue),
    Green(VoltiColour.Green),
    Orange(VoltiColour.Orange),
    Purple(VoltiColour.Purple),
    Ochre(VoltiColour.Ochre),
    ;

    val argb: Int get() = colour.full

    @get:StringRes
    val label: Int get() = colour.label

    companion object {
        fun of(argb: Int) = entries.firstOrNull { it.argb == argb }
    }
}

internal val PEN_COLOR = intPreferencesKey("pen_color")

/**
 * The last colour of the pen. The next score starts with it, also after a restart. A pen setting, kept in DataStore.
 */
class PenColorStore(context: Context) {
    private val store = context.applicationContext.dataStore

    suspend fun last(): PenColor = PenColor.of(store.data.first()[PEN_COLOR] ?: PenColor.Black.argb) ?: PenColor.Black

    /** Kept also when the reader closes immediately after, because it is in its own scope. */
    fun keep(color: PenColor) {
        scope.launch { store.edit { it[PEN_COLOR] = color.argb } }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + notSaved)
    }
}
