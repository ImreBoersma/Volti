package nl.imreboersma.volti.data

/** Part numbers in Roman numerals, as orchestral sets write them: "Corno II". */
internal val ROMAN = mapOf("i" to 1, "ii" to 2, "iii" to 3, "iv" to 4, "v" to 5, "vi" to 6, "vii" to 7, "viii" to 8)

/** What follows a number in front of an instrument: "1e hoorn", "2nd horn", "3rd", "4th", "1ste", "2de". */
internal val ORDINAL = setOf("e", "ste", "de", "st", "nd", "rd", "th")

/**
 * The part numbers of the instrument at [at]. After it, "1" is part 1 and "13" is parts 1 and 3 (two-digit numbers of
 * parts 1-4 are combined parts, as in "hoorn13"). "1-3" is 1 to 3, "1 2" and "1_2" are 1 and 2, "II" is 2. Else in
 * front of it, as an ordinal: "2e hoorn", "1st horn". Empty means no number, a part for all.
 */
internal fun partsOf(words: List<String>, at: Int): Set<Int> {
    val parts = mutableSetOf<Int>()
    var i = at + 1
    while (i < words.size && words[i] in FILLER) i++
    var previous: Int? = null
    var range = false
    var inDigits = false
    while (i < words.size) {
        val word = words[i++]
        if (word == "-") {
            range = previous != null
        } else {
            // "Hoorn 1 v2": after the part, a version of the file, not part 5.
            val version = word == "v" && previous != null && words.getOrNull(i)?.all(Char::isDigit) == true
            val numbers = numbersAfter(word, previous.takeIf { range }, inDigits).takeUnless { version } ?: break
            inDigits = word.all(Char::isDigit)
            parts += numbers
            previous = numbers.last()
            range = false
        }
    }
    if (parts.isEmpty()) ordinalBefore(words, at)?.let { parts += it }
    return parts
}

/** The highest part a range ends at: an orchestra's eighth horn, as far as [ROMAN] goes. */
private const val MAX_RANGE_END = 8

// Parts go up to 4 (1st to 4th horn): "13" is parts 1 and 3, "15" is part 15.
internal const val MAX_PART_NUMBER = 4

/**
 * The parts that a word names: "2", "13" (parts 1 and 3), "II". Null for a word that is not a number, or one too long
 * for a part, as a date is.
 */
private fun numbersIn(word: String): List<Int>? = when {
    word.all(Char::isDigit) -> {
        val digits = word.map { it.digitToInt() }
        if (word.length > 1 && digits.all { it in 1..MAX_PART_NUMBER }) digits else word.toIntOrNull()?.let(::listOf)
    }

    word in ROMAN -> listOf(ROMAN.getValue(word))

    else -> null
}

/**
 * The parts that [word] names. After a dash from part [from] (null: no dash, [fromDigits]: written in digits), the
 * range up to it. Null where the parts end.
 */
private fun numbersAfter(word: String, from: Int?, fromDigits: Boolean): List<Int>? {
    val numbers = numbersIn(word) ?: return null
    if (from == null) return numbers
    // Not a part number after the dash: the title ("Hoorn 1 - 1812 Ouverture"), or a movement in other numerals
    // ("Hoorn 1 - II Andante"). The parts end here.
    val end = numbers.first().takeIf { word.all(Char::isDigit) == fromDigits } ?: return null
    return if (end in from + 1..MAX_RANGE_END) (from..end) + numbers else null
}

/** "3rd horn": the part named before the instrument, when nothing came after it. */
private fun ordinalBefore(words: List<String>, at: Int): Int? {
    val number = words.getOrNull(at - 2)?.takeIf { it.all(Char::isDigit) } ?: return null
    return number.takeIf { words.getOrNull(at - 1) in ORDINAL }?.toIntOrNull()
}
