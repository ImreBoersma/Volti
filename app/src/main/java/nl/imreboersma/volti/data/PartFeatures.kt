package nl.imreboersma.volti.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import kotlin.math.exp

/**
 * A file, as the learner sees it for what I play in its ensemble. [common]: the ensemble's words that are in most of
 * its files ([commonWords]). The learner ignores them.
 */
internal fun features(
    me: Instrument,
    name: String,
    folders: List<String>,
    common: Set<String> = emptySet(),
): Set<String> {
    val found = mutableSetOf<String>()
    if (looksLikeMyPart(me, name, folders)) found += MATCH
    signals(me, name, folders)?.let { found += ruleFeatures(me, it) }
    found += nameFeatures(me, name, common)
    folders.flatMap(::partWords).filter { isWord(it) && it !in common }.forEach { found += WORD + it }
    return found
}

/** What the rules saw, as features: where my instrument is named, what stands next to it, its part numbers. */
private fun ruleFeatures(me: Instrument, seen: Signals): Set<String> = buildSet {
    add("rule:named")
    if (!seen.inName) add("rule:folder")
    if (seen.otherVoice) add("rule:voice")
    if (seen.otherKey) add("rule:key")
    when {
        seen.parts.isEmpty() -> add("rule:nonumber")
        seen.parts.any { it in me.parts } -> add("rule:mynumber")
        me.parts.isNotEmpty() -> add("rule:othernumber")
    }
}

/**
 * The words in a file's [name], as features. A word with a part number after it that is not mine is different
 * evidence from the word alone. For a Hoorn 1 player, "Waldhorn 1" teaches that waldhorn is my part, and "Waldhorn 2"
 * that it is not.
 */
private fun nameFeatures(me: Instrument, name: String, common: Set<String>): Set<String> = buildSet {
    val words = partWords(name.removeSuffix(".pdf").removeSuffix(".PDF"))
    words.forEachIndexed { i, word ->
        // Read as the rules read them: past a key ("Wh in F 2"), a range ("1-4"), in Roman numerals ("Wh II").
        val parts = if (isWord(word)) partsOf(words, i) else emptySet()
        // Common, but with a part number after it ("Waldhorn 2" in a horn ensemble). That still separates parts.
        if (isWord(word) && (word !in common || parts.isNotEmpty())) {
            val notMine = parts.isNotEmpty() && me.parts.isNotEmpty() && parts.none { it in me.parts }
            add(if (notMine) OTHER + word else WORD + word)
        }
    }
}

internal fun isWord(word: String) = word.length >= 2 && word.all(Char::isLetter) && !knownToRules(word)

/**
 * The words in more than half of an ensemble's files: a folder that everything is in ("Stemmen"), the ensemble's own
 * prefix. They do not separate my part from the others. The learner learns only from my decisions, so nothing would
 * stop them from looking like mine. Not used unless a part number follows them. Only from four files, because fewer
 * files say nothing about what is common.
 */
fun commonWords(files: List<EnsembleFile>): Set<String> {
    if (files.size < MIN_FILES_FOR_COMMON) return emptySet()
    val inFiles = files.flatMap { file ->
        (
            partWords(
                file.name,
            ) + file.folders.flatMap(::partWords)
            ).filter(::isWord).toSet()
    }
    return inFiles.groupingBy { it }.eachCount().filterValues { it * 2 > files.size }.keys
}

// With fewer files than this, a word in most of them says nothing about the ensemble.
private const val MIN_FILES_FOR_COMMON = 4

/** What the rules see, as features: they are pulled back to what the rules say. */
internal const val RULE = "rule:"
internal const val MATCH = RULE + "match"
internal const val WORD = "w:"
internal const val OTHER = "x:"
