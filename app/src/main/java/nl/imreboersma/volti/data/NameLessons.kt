package nl.imreboersma.volti.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** A line as Volti compares it: "Kopieren  verboden" and "KOPIEREN VERBODEN" are the same line. */
fun scanLine(text: String) = text.trim().replace(Regex("""\s+"""), " ").lowercase()

/** A line as Rename shows it from a scan: "J0HN  SM1TH" is "J0hn Sm1th" (#113). */
private fun asShown(text: String) = ocrCase(text.trim().replace(Regex("""\s+"""), " "))

/** What Volti learns when I save a name that Rename read from a scan: stamps it left out, and corrections. */
data class Lessons(val stamps: Set<String> = emptySet(), val corrections: Map<String, String> = emptyMap())

/** A changed field with at least this share of its letters kept is a correction of what OCR read, not another line. */
private const val ALIKE = 0.75

/** How much of the letters [a] and [b] share, whatever their order: "J0HN SM1TH" and "John Smith" are much alike. */
internal fun alike(a: String, b: String): Double {
    fun letters(text: String) = text.lowercase().filter(Char::isLetterOrDigit).groupingBy { it }.eachCount()
    val (x, y) = letters(a) to letters(b)
    val shared = x.entries.sumOf { (c, n) -> minOf(n, y[c] ?: 0) }
    return shared.toDouble() / maxOf(x.values.sum(), y.values.sum(), 1)
}

/** [this] with my corrections of the title and the names. Not of the part: "Hoorn 1" is right for one part only. */
fun Credits.corrected(corrections: Map<String, String>): Credits {
    fun fix(text: String?) = text?.let { corrections[scanLine(it)] ?: it }
    return copy(composer = fix(composer), arranger = fix(arranger), artist = fix(artist), title = fix(title))
}

private const val TITLE = '\u0001'
private const val BY = '\u0002'
private const val PART = '\u0003'

/**
 * The title and the name in [saved], if it has the same pieces as the name that [format] makes of [credits]. A
 * name with a piece more or less, or an empty name, is another name, and Volti cannot tell what goes with what.
 */
private fun fields(credits: Credits, format: NameFormat, saved: String): Pair<String, String?>? {
    val by = credits.composer ?: credits.artist ?: credits.arranger
    val template = format.name(
        Credits(composer = by?.let { "$BY" }, title = "$TITLE", part = credits.part?.let { "$PART" }),
    )
    val shape = template.map {
        when (it) {
            TITLE -> "(?<title>.+)"
            BY -> "(?<by>.+)"
            PART -> ".+"
            else -> Regex.escape("$it")
        }
    }.joinToString("")
    val match = Regex(shape).matchEntire(saved.trim().replace(Regex("""\s+"""), " ")) ?: return null
    return match.groups["title"]!!.value to by?.let { match.groups["by"]!!.value }
}

/**
 * What I taught Rename: OCR read [read] on a scan, Rename showed it in [format] with my [corrections], and I saved
 * [saved]. Only the title and the name teach. The part does not: a part number is right for one part only.
 * - A field that I changed a little ("J0HN SM1TH" to "John Smith") is a correction. A field that I changed back to
 *   what OCR read gives a correction to itself, which removes the old one.
 * - A title that I replaced with something else ("ORKEST ARCHIEF" to "Farandole") was the wrong line: a stamp.
 * - A field that I made shorter or longer ("Georges Bizet" to "Bizet") teaches nothing. That is how I want it in
 *   this name, and the line is still right for the next scan.
 */
fun lessons(read: Credits, format: NameFormat, corrections: Map<String, String>, saved: String): Lessons {
    val title = read.title ?: return Lessons()
    val (newTitle, newBy) = fields(read, format, saved) ?: return Lessons()
    val by = read.composer ?: read.artist ?: read.arranger
    val changes = listOf(title to newTitle, by to newBy).mapNotNull { (old, new) ->
        if (old == null || new == null) null else Triple(old, new, change(old, new, corrections))
    }
    return Lessons(
        stamps = changes.take(1).filter { it.third == Change.OTHER_LINE }.map { scanLine(it.first) }.toSet(),
        corrections = changes.filter { it.third == Change.CORRECTION }.associate { scanLine(it.first) to it.second },
    )
}

private enum class Change { NONE, CORRECTION, OTHER_LINE }

/** What it means that I saved [new] where OCR read [old], and Rename showed it with my [corrections]. */
private fun change(old: String, new: String, corrections: Map<String, String>): Change {
    val (was, now) = scanLine(old) to scanLine(new)
    // With the capitals, so that "Mccartney" to "McCartney" is a correction too. Not a line all in capitals: Rename
    // shows it with the capitals of a title anyway.
    return when {
        asShown(new) == asShown(corrections[was] ?: old) -> Change.NONE
        now == was -> Change.CORRECTION
        was in now || now in was -> Change.NONE
        alike(old, new) >= ALIKE -> Change.CORRECTION
        else -> Change.OTHER_LINE
    }
}

internal val NAME_STAMPS = stringSetPreferencesKey("name_stamps")
internal val NAME_CORRECTIONS = stringSetPreferencesKey("name_corrections")
private const val SEPARATOR = "\u0000"

/** A correction as DataStore keeps it, in a set of text. */
internal fun correctionEntry(wrong: String, right: String) = wrong + SEPARATOR + right

/** The wrong and the right text of [entry]. Null for an entry without both. */
internal fun correctionOf(entry: String) = entry.split(
    SEPARATOR,
    limit = 2,
).takeIf { it.size == 2 }?.let { it[0] to it[1] }

/**
 * [entries] with [added]. An added correction replaces the one of the same text. A correction back to what Rename shows
 * removes it.
 */
internal fun withCorrections(entries: Set<String>, added: Map<String, String>): Set<String> =
    entries.filterTo(HashSet()) { correctionOf(it)?.first !in added } +
        // Back to what Rename shows for that text: then there is nothing to correct.
        added.filter { (wrong, right) -> asShown(right) != asShown(wrong) }.map { (wrong, right) ->
            correctionEntry(
                wrong,
                right,
            )
        }

/** What Rename learned from me, on this device only. Settings shows it, and I can forget each item. */
class NameLearning(context: Context, private val store: DataStore<Preferences> = context.applicationContext.dataStore) {
    val lessons: Flow<Lessons> = store.data.map { prefs ->
        Lessons(prefs[NAME_STAMPS].orEmpty(), prefs[NAME_CORRECTIONS].orEmpty().mapNotNull(::correctionOf).toMap())
    }.flowOn(Dispatchers.IO)

    /** I saved [saved] where Rename showed what OCR read on a scan, [read], in [format]. */
    suspend fun learn(read: Credits, format: NameFormat, saved: String) {
        store.edit { prefs ->
            val entries = prefs[NAME_CORRECTIONS].orEmpty()
            val learned = lessons(read, format, entries.mapNotNull(::correctionOf).toMap(), saved)
            if (learned.stamps.isNotEmpty()) prefs[NAME_STAMPS] = prefs[NAME_STAMPS].orEmpty() + learned.stamps
            if (learned.corrections.isNotEmpty()) {
                prefs[NAME_CORRECTIONS] = withCorrections(
                    entries,
                    learned.corrections,
                )
            }
        }
    }

    suspend fun forgetStamp(line: String) {
        store.edit { it[NAME_STAMPS] = it[NAME_STAMPS].orEmpty() - line }
    }

    suspend fun forgetCorrection(wrong: String) {
        store.edit { prefs ->
            prefs[NAME_CORRECTIONS] = prefs[NAME_CORRECTIONS].orEmpty().filterNot {
                correctionOf(
                    it,
                )?.first == wrong
            }.toSet()
        }
    }
}
