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
 * Part learning finds which files are my part, from what I decided. It is a small logistic regression that the tablet
 * trains on the parts I marked as mine and the suggestions I refused. It reads a file as features: the words in its
 * name and folders, and what the rules in PartMatch see. These are relative to what I play in that ensemble, so Hoorn 1
 * in one ensemble and Hoorn 2 in another do not contradict. It starts as the rules and moves from them only with proof.
 */

/**
 * Which instruments learn together. This is the family that the rules know ("horn" for Hoorn 1 and F Horn 2), else
 * the first word I typed. A horn word that Volti learns in one ensemble helps every ensemble where I play horn.
 */
fun instrumentGroup(instrument: String): String {
    val me = parseInstrument(instrument)
    return me.family ?: me.words.firstOrNull() ?: searchable(instrument)
}

/** What Volti learned for one instrument group: a weight per feature, and how sure it is of a file. */
class PartModel internal constructor(private val bias: Double, private val weights: Map<String, Double>) {
    /** How likely [features] are my part: 0 to 1. */
    internal fun chance(features: Set<String>): Double = sigmoid(bias + features.sumOf { weights[it] ?: 0.0 })

    /**
     * The words that count most, for and against. Settings shows them, so that I can forget them. Only the words
     * that changed the outcome noticeably, the strongest first.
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
        /** Before Volti learns anything. The rules are sure enough to suggest what they match, and nothing else. */
        val RULES = PartModel(PRIOR_BIAS, mapOf(MATCH to PRIOR_MATCH))
    }
}

/** Words that make a file more likely mine ([yes]) or not ([no]). */
data class Learned(val yes: List<String>, val no: List<String>)

private const val PRIOR_BIAS = -2.0
private const val PRIOR_MATCH = 4.0

/** A word counts only when it is in this many of my decisions. One odd file teaches nothing. */
private const val SUPPORT = 2

/** How strongly Volti pulls the weight of a word back to zero. Two decisions with the word are enough to learn it. */
private const val PULL = 0.02

/** What the rules see counts as this many decisions. One or two of mine do not outweigh it, but a handful do. */
private const val RULES_WEIGHT = 3.0

private const val STEPS = 400
private const val RATE = 1.0
private const val SHOWN = 1.0
private const val SHOWN_MOST = 8

private fun sigmoid(x: Double) = 1.0 / (1.0 + exp(-x))

/** One decision: a file's features, and whether I said it is mine. */
internal class Example(val features: Set<String>, val mine: Boolean)

/**
 * Trains on [examples] with full-batch gradient descent, so the same decisions always give the same model. It ignores
 * words in fewer than [SUPPORT] decisions, and [forgotten] words.
 */
internal fun train(examples: List<Example>, forgotten: Set<String> = emptySet()): PartModel {
    if (examples.isEmpty()) return PartModel.RULES
    val counts = examples.flatMap { it.features }.groupingBy { it }.eachCount()
    // What the rules match is always there. Decisions only on parts that the rules missed do not disable the rules.
    val kept = (counts.keys + MATCH).filter { f ->
        val word = f.removePrefix(WORD).removePrefix(OTHER).takeIf { f.startsWith(WORD) || f.startsWith(OTHER) }
        word == null || (counts.getValue(f) >= SUPPORT && word !in forgotten)
    }.sorted()
    val index = kept.withIndex().associate { (i, f) -> f to i }
    val rows = examples.map { e -> e.features.mapNotNull { index[it] }.toIntArray() to if (e.mine) 1.0 else 0.0 }
    val prior = DoubleArray(kept.size) { if (kept[it] == MATCH) PRIOR_MATCH else 0.0 }
    val w = prior.copyOf()
    // The bias stays the bias of the rules. With only parts I marked and none that I refused, it would increase until
    // every file looked like mine. Only what a file has changes its chance.
    val bias = PRIOR_BIAS
    val n = examples.size.toDouble()
    val pull = DoubleArray(kept.size) { if (kept[it].startsWith(RULE)) RULES_WEIGHT / n else PULL }
    repeat(STEPS) {
        val grad = DoubleArray(w.size)
        for ((row, label) in rows) {
            val error = sigmoid(bias + row.sumOf { w[it] }) - label
            row.forEach { grad[it] += error }
        }
        // Volti calculates the pull back to the rules exactly, not as a step. With one decision it is three times the
        // rest, and a step that large would overshoot and grow without end.
        for (i in w.indices) w[i] = (w[i] - RATE * grad[i] / n + RATE * pull[i] * prior[i]) / (1 + RATE * pull[i])
    }
    return PartModel(bias, kept.withIndex().associate { (i, f) -> f to w[i] })
}

/**
 * A model per instrument group, from every decision in every ensemble: what I marked as mine, or refused.
 * [forgotten] has, per group, the words that I told Volti to forget.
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

// Volti suggests a file as mine when the model thinks that it is more likely than not.
private const val SUGGEST_ABOVE = 0.5

/**
 * Whether a file looks like my part, to [model] (the rules, before Volti learns anything). [common] is the
 * [commonWords] of its ensemble. This is only a suggestion. I decide.
 */
fun suggested(model: PartModel?, instrument: String, file: EnsembleFile, common: Set<String> = emptySet()): Boolean =
    (model ?: PartModel.RULES).chance(
        features(parseInstrument(instrument), file.name, file.folders, common),
    ) > SUGGEST_ABOVE

internal val FORGOTTEN = stringSetPreferencesKey("forgotten_part_words")

/** Words I told Volti to forget, per instrument group, to undo a wrong lesson. A setting: it changes no row. */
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

    /** I told Volti to forget it by mistake. Now [word] counts again for [group]. */
    suspend fun remember(group: String, word: String) {
        store.edit { it[FORGOTTEN] = it[FORGOTTEN].orEmpty() - (group + SEPARATOR + word) }
    }

    private companion object {
        const val SEPARATOR = "\u0000"
    }
}

/**
 * What Volti learned from every decision in every ensemble, per instrument group. There is one for the whole app, and
 * the screens that show it share it. Volti learns again only when a name, folder or decision changes (not for a
 * download), and only after a burst of changes (an import, a sync) ends.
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

/** Only what part learning reads. A download, an opened version or a rename of mine changes nothing that it learns. */
private fun EnsembleFile.forLearning() =
    EnsembleFile(ensembleId, fileId, null, name, folders, "", 0, mine = mine, decided = decided)
