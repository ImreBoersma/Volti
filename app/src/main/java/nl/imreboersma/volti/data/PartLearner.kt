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

/** How strongly a word's weight is pulled back to nothing: two decisions with it are enough to learn it. */
private const val PULL = 0.02

/** What the rules see counts as this many decisions: one or two of mine don't outweigh it, a handful do. */
private const val RULES_WEIGHT = 3.0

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
    // What the rules match is always there: decisions only on parts they missed don't turn the rules off.
    val kept = (counts.keys + MATCH).filter { f ->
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
    val pull = DoubleArray(kept.size) { if (kept[it].startsWith(RULE)) RULES_WEIGHT / n else PULL }
    repeat(STEPS) {
        val grad = DoubleArray(w.size)
        for ((row, label) in rows) {
            val error = sigmoid(bias + row.sumOf { w[it] }) - label
            row.forEach { grad[it] += error }
        }
        // The pull back to the rules taken exactly, not as a step: with one decision it is three times the rest, and a
        // step that large would overshoot and grow without end.
        for (i in w.indices) w[i] = (w[i] - RATE * grad[i] / n + RATE * pull[i] * prior[i]) / (1 + RATE * pull[i])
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

// A file is suggested as mine when the model thinks it more likely than not.
private const val SUGGEST_ABOVE = 0.5

/**
 * Whether a file looks like my part, to [model] (the rules, before anything is learned). [common]: its ensemble's
 * [commonWords]. A suggestion only: I decide.
 */
fun suggested(model: PartModel?, instrument: String, file: EnsembleFile, common: Set<String> = emptySet()): Boolean =
    (model ?: PartModel.RULES).chance(
        features(parseInstrument(instrument), file.name, file.folders, common),
    ) > SUGGEST_ABOVE

internal val FORGOTTEN = stringSetPreferencesKey("forgotten_part_words")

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
