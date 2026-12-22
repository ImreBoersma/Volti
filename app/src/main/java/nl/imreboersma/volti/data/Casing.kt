package nl.imreboersma.volti.data

/** Short words that are lower case in a title or a name, except as the first word: "Ludwig van Beethoven". */
private val SMALL = setOf(
    "de", "het", "een", "en", "van", "der", "den", "ter", "op", "uit", "voor", "met", "aan", "bij",
    "the", "an", "and", "of", "in", "on", "for", "to", "at", "from", "with",
    "la", "le", "les", "des", "du", "et", "à", "d'un", "d'une", "di", "da", "del", "della", "y",
    "von", "und", "im", "am", "zu", "für",
)

/** Roman numerals up to 39, as in "Suite II": they stay in capitals. Not "MIX" or "DI". */
private val ROMAN_NUMBER = Regex("X{0,3}(IX|IV|V?I{0,3})")

/** Catalogue letters before a work number: "BWV 846", "KV525". */
private val CATALOGUE = Regex("(BWV|HWV|KV|RV|TWV)\\d*")

/** A key with a flat, "Bb": a title in capitals still has it in lower case. */
private val FLAT_KEY = Regex("""\b[A-G]b\b""")

/** A word after which the next word starts a part of the title: "Star Wars - The Force Awakens". */
private val BREAK = setOf("-", "–", "—", ":")

/**
 * A title or a name as OCR read it from a scan, with its capitals as a title has them: "DANSE MACABRE" is
 * "Danse Macabre". A print often has the title in capitals, and I do not want to type it again. A line in mixed case
 * stays as it is: there the print shows the capitals, as in "McCartney".
 */
fun ocrCase(text: String): String {
    val letters = text.replace(FLAT_KEY, "").filter(Char::isLetter)
    if (letters != letters.uppercase() && letters != letters.lowercase()) return text
    val words = text.split(' ')
    return words.mapIndexed { i, word ->
        val upper = word.uppercase()
        val core = upper.trim { !it.isLetterOrDigit() }
        val first = i == 0 || words[i - 1] in BREAK || words[i - 1].endsWith(':')
        when {
            core.isNotEmpty() && (ROMAN_NUMBER.matches(core) || CATALOGUE.matches(core)) -> upper

            !first && word.lowercase() in SMALL -> word.lowercase()

            // French "l'" and "d'" inside a title: "Prélude à l'Après-Midi".
            !first && Regex("[ld]['’].+").matches(word.lowercase()) -> word.take(1).lowercase() + capitalised(
                word.lowercase(),
            ).drop(1)

            else -> capitalised(word.lowercase())
        }
    }.joinToString(" ")
}

/**
 * A capital at the start, after a hyphen, a slash or a full stop, and after "O'", "L'" or "D'": "Rimsky-Korsakov",
 * "J.S.", "O'Brien". Not after a digit ("1st") and not in "I'm".
 */
private fun capitalised(word: String): String {
    val chars = word.toCharArray()
    var start = true
    for (i in chars.indices) {
        if (start && chars[i].isLetter()) chars[i] = chars[i].titlecaseChar()
        if (chars[i].isLetterOrDigit()) start = false
        start = start || chars[i] in "-/." || (chars[i] in "'’" && i == 1 && word[0] in "dlo")
    }
    // Dutch "IJ" is one letter: "IJssel".
    if (word.startsWith("ij")) chars[1] = 'J'
    return String(chars)
}
