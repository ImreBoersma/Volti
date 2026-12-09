package nl.imreboersma.volti.data

/**
 * Instruments by their names in Dutch and English parts, with abbreviations. The match uses the whole words of a
 * file, so "flugelhorn" is not a horn, and "clarinetto" is not "clarinet" unless the list has it.
 */
private val FAMILIES: Map<String, Set<String>> = mapOf(
    "horn" to setOf("horn", "hoorn", "hn", "cor", "corno", "corni", "horns", "hoorns"),
    "clarinet" to setOf("clarinet", "klarinet", "cl", "clar", "clarinetto", "clarinets", "klarinetten"),
    "trumpet" to setOf("trumpet", "trompet", "tp", "tpt", "trp", "tromba", "trumpets", "trompetten"),
    "cornet" to setOf("cornet", "kornet", "cornets"),
    "flugelhorn" to setOf("flugelhorn", "bugel", "flh", "flugel"),
    "trombone" to setOf("trombone", "tb", "tbn", "trb", "trombones"),
    "euphonium" to setOf("euphonium", "euph", "euphoniums"),
    "tuba" to setOf("tuba", "tubas"),
    "flute" to setOf("flute", "fluit", "fl", "flauto", "flutes", "fluiten"),
    "piccolo" to setOf("piccolo", "picc", "pic"),
    "oboe" to setOf("oboe", "hobo", "ob", "oboes"),
    "bassoon" to setOf("bassoon", "fagot", "fg", "bsn", "fagotto"),
    "saxophone" to setOf("saxophone", "saxofoon", "sax", "saxes", "altsax", "tenorsax", "baritonsax", "sopraansax"),
    "percussion" to setOf("percussion", "slagwerk", "perc", "drums", "drumstel", "timpani", "pauken", "mallets"),
    "violin" to setOf("violin", "viool", "vl", "vln", "violino"),
    "viola" to setOf("viola", "altviool", "vla"),
    "cello" to setOf("cello", "violoncello", "vc"),
    "double bass" to setOf("contrabas", "kb", "cb"),
)

/** Voices within a family: when both the instrument and a file name one, they must be the same. */
private val VOICES: Map<String, Set<String>> = mapOf(
    "soprano" to setOf("soprano", "sopraan", "sopraansax"),
    "alto" to setOf("alto", "alt", "altsax"),
    "tenor" to setOf("tenor", "tenorsax"),
    "baritone" to setOf("baritone", "bariton", "bari", "baritonsax"),
    "bass" to setOf("bass", "bas", "basso"),
)

/** Words between an instrument and its part number that say nothing about the part: "Horn in F 1", "Hoorn F 1_2". */
internal val FILLER =
    setOf("in", "f", "bb", "b", "eb", "es", "bes", "c", "d", "a", "g", "e", "part", "partij", "stem", "nr", "no")

/** Keys, as written next to an instrument: "Bb clarinet", "Es klarinet", "Hoorn in F". */
internal val KEYS: Map<String, String> = mapOf(
    "bb" to "bb",
    "bes" to "bb",
    "b" to "bb",
    "eb" to "eb",
    "es" to "eb",
    "f" to "f",
    "c" to "c",
)

/** Words, made searchable, with letters and digits apart: "hoorn13" is "hoorn", "13". "1-2" is "1", "-", "2". */
internal fun partWords(text: String): List<String> =
    Regex("[\\p{L}]+|[0-9]+|-").findAll(searchable(text)).map { it.value }.toList()

/** Whether the rules already read [word]: an instrument, voice, key, filler, ordinal or Roman numeral. Not a lesson. */
internal fun knownToRules(word: String) = familyOf(
    word,
) != null || voiceOf(word) != null || word in FILLER || word in KEYS || word in ORDINAL || word in ROMAN

internal fun familyOf(word: String) = FAMILIES.entries.firstOrNull { word in it.value }?.key
internal fun voiceOf(word: String) = VOICES.entries.firstOrNull { word in it.value }?.key

/**
 * The words that say something about the instrument at [at]: itself, the word before it, and the word after it
 * (past an "in"). Here, dashes are not words: "F-hoorn" is "f", "hoorn". The rules read keys and voices only from
 * these words, so "Alto" in a title does not make a tenor part an alto part.
 */
private fun around(words: List<String>, at: Int): List<String> {
    val before = words.subList(0, at).lastOrNull { it != "-" }
    val after = words.drop(
        at + 1,
    ).filter { it != "-" }.let { rest -> if (rest.firstOrNull() == "in") rest.drop(1) else rest }.firstOrNull()
    return listOfNotNull(words[at], before, after)
}

/** What I play, read from what I typed: "F Horn 1" is horn in F, part 1. "Alto sax" is saxophone, alto, any part. */
data class Instrument(
    val family: String?,
    val voice: String?,
    val key: String?,
    val parts: Set<Int>,
    val words: List<String>,
)

fun parseInstrument(text: String): Instrument {
    val words = partWords(text)
    val at = words.indexOfFirst { familyOf(it) != null }
    val near = if (at >= 0) around(words, at) else words
    val numbers = words.filter { it.all(Char::isDigit) }.mapNotNull(String::toIntOrNull).toSet()
    return Instrument(
        family = words.getOrNull(at)?.let(::familyOf),
        voice = near.firstNotNullOfOrNull(::voiceOf),
        key = if (at >= 0) near.firstNotNullOfOrNull { KEYS[it] } else null,
        parts = if (at >= 0) partsOf(words, at) else numbers,
        words = words.filter { w -> !w.all(Char::isDigit) && w != "-" && w !in FILLER },
    )
}

/**
 * What the rules see in a file for what I play. Where my instrument is named ([inName]: in the file name, else in a
 * folder on the path), whether another voice or key is next to it, and its part numbers there. Null when the file
 * does not name my instrument.
 */
data class Signals(val inName: Boolean, val otherVoice: Boolean, val otherKey: Boolean, val parts: Set<Int>)

fun signals(me: Instrument, name: String, folders: List<String>): Signals? {
    if (me.family == null && me.words.isEmpty()) return null
    // The file name first, because its part number counts. A folder only gives the instrument.
    val texts = listOf(name.removeSuffix(".pdf").removeSuffix(".PDF")) + folders.reversed()
    return texts.withIndex().firstNotNullOfOrNull { (i, text) -> signalsIn(me, partWords(text), inName = i == 0) }
}

/** [signals] in the [words] of one name. Null when they do not name my instrument. */
private fun signalsIn(me: Instrument, words: List<String>, inName: Boolean): Signals? {
    val at = words.indexOfFirst { word -> if (me.family != null) familyOf(word) == me.family else word in me.words }
    if (at < 0) return null
    val near = around(words, at)
    val voice = near.firstNotNullOfOrNull(::voiceOf)
    val key = near.firstNotNullOfOrNull { KEYS[it] }
    return Signals(
        inName = inName,
        otherVoice = voice != me.voice && voice != null,
        otherKey = me.key != null && key != null && key != me.key,
        parts = partsOf(words, at),
    )
}

/**
 * Whether a file looks like my part. Its name or a folder on the path names my instrument. Next to it, there is no
 * other key than mine and no other voice than mine (none if I named none: a bass clarinet is not my clarinet). Its
 * part numbers, if it has any, include mine. This is only a suggestion. I decide.
 */
fun looksLikeMyPart(me: Instrument, name: String, folders: List<String>): Boolean {
    val seen = signals(me, name, folders) ?: return false
    val myPart = me.parts.isEmpty() || seen.parts.isEmpty() || seen.parts.any { it in me.parts }
    return !seen.otherVoice && !seen.otherKey && myPart
}
