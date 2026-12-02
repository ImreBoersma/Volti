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

/*
 * Learning which files are my part, from what I decided: a small logistic regression, trained on the tablet on the
 * parts I marked as mine and the suggestions I turned down. It reads a file as features: the words in its name and
 * folders, and what the rules in PartMatch see, relative to what I play in that ensemble (so Hoorn 1 in one ensemble
 * and Hoorn 2 in another don't contradict). It starts out as the rules and only moves away from them with evidence.
 */

/**
 * A file, as the learner sees it for what I play in its ensemble. [common]: the ensemble's words that are in most of
 * its files ([commonWords]), left out.
 */
internal fun features(
    me: Instrument,
    name: String,
    folders: List<String>,
    common: Set<String> = emptySet(),
): Set<String> {
    val found = mutableSetOf<String>()
    if (looksLikeMyPart(me, name, folders)) found += MATCH
    signals(me, name, folders)?.let { seen ->
        found += "rule:named"
        if (!seen.inName) found += "rule:folder"
        if (seen.otherVoice) found += "rule:voice"
        if (seen.otherKey) found += "rule:key"
        when {
            seen.parts.isEmpty() -> found += "rule:nonumber"
            seen.parts.any { it in me.parts } -> found += "rule:mynumber"
            me.parts.isNotEmpty() -> found += "rule:othernumber"
        }
    }
    // A word followed by a part number that isn't mine is other evidence than the word alone: for a Hoorn 1 player,
    // "Waldhorn 1" teaches that waldhorn is my part, "Waldhorn 2" that it isn't.
    val nameWords = partWords(name.removeSuffix(".pdf").removeSuffix(".PDF"))
    nameWords.forEachIndexed { i, word ->
        if (!isWord(word)) return@forEachIndexed
        val number = nameWords.getOrNull(i + 1)?.takeIf { n -> n.all(Char::isDigit) }
        // Common, but with a part number after it ("Waldhorn 2" in a horn ensemble): that still tells parts apart.
        if (word in common && number == null) return@forEachIndexed
        found += if (number != null && me.parts.isNotEmpty() && partNumbers(
                number,
            ).none { it in me.parts }
        ) {
            OTHER + word
        } else {
            WORD + word
        }
    }
    folders.flatMap(::partWords).filter { isWord(it) && it !in common }.forEach { found += WORD + it }
    return found
}

private fun isWord(word: String) = word.length >= 2 && word.all(Char::isLetter) && !knownToRules(word)

/**
 * The words in more than half of an ensemble's files: a folder everything is in ("Stemmen"), the ensemble's own prefix.
 * They can't tell my part from the others, and as only my decisions are learned from, nothing would keep them from
 * looking like mine. Left out unless a part number follows them. Only from four files: fewer say nothing about what
 * is common.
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

// Fewer files than this, and a word in most of them says nothing about the ensemble.
private const val MIN_FILES_FOR_COMMON = 4

// Parts go up to 4 (1st to 4th horn): "13" is parts 1 and 3, "15" is part 15.
private const val MAX_PART_NUMBER = 4

// A file is suggested as mine when the model thinks it more likely than not.
private const val SUGGEST_ABOVE = 0.5

/** "1" is part 1, "13" parts 1 and 3, as the rules read them. */
private fun partNumbers(n: String): List<Int> {
    val digits = n.map { it.digitToInt() }
    return if (n.length > 1 && digits.all { it in 1..MAX_PART_NUMBER }) digits else listOf(n.toInt())
}

private const val MATCH = "rule:match"
private const val WORD = "w:"
private const val OTHER = "x:"

/**
 * Which instruments learn together: the family the rules know ("horn" for Hoorn 1 and F Horn 2), else the first word
 * I typed. A horn word learned in one ensemble helps every ensemble where I play horn.
 */
fun instrumentGroup(instrument: String): String {
    val me = parseInstrument(instrument)
    return me.family ?: me.words.firstOrNull() ?: searchable(instrument)
}

/** What was learned for one instrument group: a weight per feature, and how sure it is of a file. */
class PartModel internal constructor(private val bias: Double, private val weights: Map<String, Double>) {
    /** How likely [features] are my part: 0 to 1. */
    internal fun chance(features: Set<String>): Double = sigmoid(bias + features.sumOf { weights[it] ?: 0.0 })

    /**
     * The words that count most, for and against: what Settings shows, to forget. Only words that changed the
     * outcome noticeably, strongest first.
     */
    val learned: Learned
        get() {
            val words = weights.filterKeys { it.startsWith(WORD) }.mapKeys { it.key.removePrefix(WORD) }
            return Learned(
                yes = words.filterValues { it > SHOWN }.entries.sortedByDescending { it.value }.map { it.key }.take(
                    SHOWN_MOST,
                ),
                no = words.filterValues { it < -SHOWN }.entries.sortedBy { it.value }.map { it.key }.take(SHOWN_MOST),
            )
        }

    companion object {
        /** Before anything is learned: the rules, sure enough to suggest what they match and nothing else. */
        val RULES = PartModel(PRIOR_BIAS, mapOf(MATCH to PRIOR_MATCH))
    }
}

/** Words that make a file more likely mine ([yes]) or not ([no]). */
data class Learned(val yes: List<String>, val no: List<String>)

private const val PRIOR_BIAS = -2.0
private const val PRIOR_MATCH = 4.0

/** A word counts only once it is in this many of my decisions: one odd file teaches nothing. */
private const val SUPPORT = 2

/** How strongly the weights are pulled back to the rules: with few decisions, the rules still lead. */
private const val PULL = 0.02

private const val STEPS = 400
private const val RATE = 1.0
private const val SHOWN = 1.0
private const val SHOWN_MOST = 8

private fun sigmoid(x: Double) = 1.0 / (1.0 + exp(-x))

/** One decision: a file's features, and whether I said it is mine. */
internal class Example(val features: Set<String>, val mine: Boolean)

/**
 * Trains on [examples]: full-batch gradient descent, so the same decisions always give the same model. Words in fewer
 * than [SUPPORT] decisions, and [forgotten] words, are left out.
 */
internal fun train(examples: List<Example>, forgotten: Set<String> = emptySet()): PartModel {
    if (examples.isEmpty()) return PartModel.RULES
    val counts = examples.flatMap { it.features }.groupingBy { it }.eachCount()
    val kept = counts.keys.filter { f ->
        val word = f.removePrefix(WORD).removePrefix(OTHER).takeIf { f.startsWith(WORD) || f.startsWith(OTHER) }
        word == null || (counts.getValue(f) >= SUPPORT && word !in forgotten)
    }.sorted()
    val index = kept.withIndex().associate { (i, f) -> f to i }
    val rows = examples.map { e -> e.features.mapNotNull { index[it] }.toIntArray() to if (e.mine) 1.0 else 0.0 }
    val prior = DoubleArray(kept.size) { if (kept[it] == MATCH) PRIOR_MATCH else 0.0 }
    val w = prior.copyOf()
    // The bias stays the rules': with only parts I marked and none turned down, it would drift up until every file
    // looked like mine. Only what a file has moves its chance.
    val bias = PRIOR_BIAS
    val n = examples.size.toDouble()
    repeat(STEPS) {
        val grad = DoubleArray(w.size)
        for ((row, label) in rows) {
            val error = sigmoid(bias + row.sumOf { w[it] }) - label
            row.forEach { grad[it] += error }
        }
        for (i in w.indices) w[i] -= RATE * (grad[i] / n + PULL * (w[i] - prior[i]))
    }
    return PartModel(bias, kept.withIndex().associate { (i, f) -> f to w[i] })
}

/**
 * A model per instrument group, from every decision in every ensemble: what I marked mine, or turned down. [forgotten]:
 * per group, words I told Volti to forget.
 */
fun learnParts(
    ensembles: List<Ensemble>,
    files: List<EnsembleFile>,
    forgotten: Map<String, Set<String>> = emptyMap(),
): Map<String, PartModel> {
    val byId = ensembles.associateBy { it.id }
    val common = files.groupBy { it.ensembleId }.mapValues { commonWords(it.value) }
    return files.filter { it.decided || it.mine }
        .mapNotNull { file -> byId[file.ensembleId]?.let { it to file } }
        .groupBy({ (ensemble, _) -> instrumentGroup(ensemble.instrument) }) { (ensemble, file) ->
            Example(
                features(parseInstrument(ensemble.instrument), file.name, file.folders, common[ensemble.id].orEmpty()),
                file.mine,
            )
        }
        .mapValues { (group, examples) -> train(examples, forgotten[group].orEmpty()) }
}

/**
 * Whether a file looks like my part, to [model] (the rules, before anything is learned). [common]: its ensemble's
 * [commonWords]. A suggestion only: I decide.
 */
fun suggested(model: PartModel?, instrument: String, file: EnsembleFile, common: Set<String> = emptySet()): Boolean =
    (model ?: PartModel.RULES).chance(
        features(parseInstrument(instrument), file.name, file.folders, common),
    ) > SUGGEST_ABOVE

private val FORGOTTEN = stringSetPreferencesKey("forgotten_part_words")

/** Words I told Volti to forget, per instrument group: a wrong lesson undone. A setting: it changes no row. */
class ForgottenWords(
    context: Context,
    private val store: DataStore<Preferences> = context.applicationContext.dataStore,
) {
    val words: Flow<Map<String, Set<String>>> = store.data.map { prefs ->
        prefs[FORGOTTEN].orEmpty().mapNotNull { it.split(SEPARATOR, limit = 2).takeIf { pair -> pair.size == 2 } }
            .groupBy({ it[0] }, { it[1] }).mapValues { it.value.toSet() }
    }.flowOn(Dispatchers.IO)

    suspend fun forget(group: String, word: String) {
        store.edit { it[FORGOTTEN] = it[FORGOTTEN].orEmpty() + (group + SEPARATOR + word) }
    }

    /** Forgotten by mistake: [word] counts again for [group]. */
    suspend fun remember(group: String, word: String) {
        store.edit { it[FORGOTTEN] = it[FORGOTTEN].orEmpty() - (group + SEPARATOR + word) }
    }

    private companion object {
        const val SEPARATOR = "\u0000"
    }
}

/**
 * What was learned from every decision in every ensemble, per instrument group: one for the whole app, shared by the
 * screens that show it. Learned again only when a name, folder or decision changes (not for a download), and once a
 * burst of changes (an import, a sync) is over.
 */
class PartLearning private constructor(context: Context) {
    val forgotten = ForgottenWords(context)
    private val db = VoltiDatabase.get(context)

    @OptIn(FlowPreview::class)
    val models: SharedFlow<Map<String, PartModel>> = combine(
        db.ensembles().all(),
        db.files().everywhere().map { files -> files.map { it.forLearning() } }.distinctUntilChanged().debounce(
            QUIET_MS,
        ),
        forgotten.words,
        ::learnParts,
    ).flowOn(Dispatchers.Default).shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    companion object {
        private const val QUIET_MS = 300L
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        @Volatile
        private var instance: PartLearning? = null

        fun get(context: Context): PartLearning = instance ?: synchronized(this) {
            instance ?: PartLearning(context.applicationContext).also { instance = it }
        }
    }
}

/** Only what learning reads: a download, an opened version or a rename of mine changes nothing it learns. */
private fun EnsembleFile.forLearning() =
    EnsembleFile(ensembleId, fileId, null, name, folders, "", 0, mine = mine, decided = decided)
