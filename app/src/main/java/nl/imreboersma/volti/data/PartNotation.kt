package nl.imreboersma.volti.data

/** Keys as a name writes them: the flat with its sign. */
private val KEY_NAMES = mapOf("bb" to "B♭", "eb" to "E♭", "f" to "F", "c" to "C")

/** Parts in a row from this many on are a range: "Horn 1-8", not "Horn 1/2/3/4/5/6/7/8". */
private const val RANGE = 3

/**
 * [part] in one notation: key, instrument, part numbers. [name] gives the instrument in Volti's language, from its
 * voice and family ("alto", "saxophone" is "Alto Saxophone", or "Altsaxofoon" in Dutch). "1st Horn in F" and
 * "Hoorn 1 (F)" are both "F Horn 1"; "Altsax 2 Es" is "E♭ Alto Saxophone 2"; "Horn 3-4" is "Horn 3/4". The part stays
 * as written when the notation cannot say all of it (see [sayable]).
 */
fun partNotation(part: String, name: (voice: String?, family: String) -> String): String {
    val instrument = parseInstrument(part)
    val family = instrument.family ?: return part
    val words = partWords(part).filter { it != "-" }
    val numbers = words.mapNotNull(String::toIntOrNull).toSet()
    // The part names only the instrument, so a number in it is a part, also before a key: "2e Bes klarinet".
    val parts = instrument.parts.ifEmpty { numbers }
    if (family == "percussion" || !numbers.all { it in parts } || !sayable(words, instrument)) return part
    return listOfNotNull(
        // Anywhere in the part: "Hoorn 1 (F)".
        words.firstNotNullOfOrNull { KEYS[it] }?.let(KEY_NAMES::get),
        name(instrument.voice, family),
        numbered(parts.sorted()),
    ).joinToString(" ")
}

/**
 * Whether the notation says every word of [words]: one instrument (not a doubling, "Flute 1 & Piccolo"), only its own
 * voice ("Trombone 3 (Bass)" is not a bass trombone), at most one key ("Horn in F/Eb"), an ordinal only after its
 * number (the "e" of "Horn in E" is a key, the "e" of "Flauto 1 e 2" is "and"), and no other word ("Horn 1 solo",
 * "Clarinet in A").
 */
private fun sayable(words: List<String>, instrument: Instrument): Boolean = words.count { familyOf(it) != null } == 1 &&
    words.all { voiceOf(it) == null || voiceOf(it) == instrument.voice } &&
    words.count { it in KEYS } <= 1 &&
    words.withIndex().all { (i, word) ->
        when {
            word.all(Char::isDigit) -> true
            word in ORDINAL -> words.getOrNull(i - 1)?.all(Char::isDigit) == true
            word in FILLER && word !in KEYS -> word in setOf("in", "part", "partij", "stem", "nr", "no")
            else -> knownToRules(word)
        }
    }

/** The part numbers: "1/2", or a range for many in a row ("1-8"). Null for none. */
private fun numbered(parts: List<Int>): String? = when {
    parts.isEmpty() -> null
    parts.size >= RANGE && parts.last() - parts.first() == parts.size - 1 -> "${parts.first()}-${parts.last()}"
    else -> parts.joinToString("/")
}
