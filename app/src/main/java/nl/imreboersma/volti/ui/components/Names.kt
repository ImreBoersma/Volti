package nl.imreboersma.volti.ui.components

import java.text.BreakIterator

/**
 * The most lines a name from outside Volti takes (a Drive file or folder, a shared PDF): one with line breaks or
 * thousands of characters mustn't push the parts I need off the stand. The Rename dialogue shows the whole file name.
 */
const val NAME_LINES = 2

/** The most characters of a name from outside inside a sentence ("Bolero.pdf wasn't imported: …"). */
const val NAME_CHARS = 80

/**
 * A name from outside as part of a sentence: on one line, and cut off after [NAME_CHARS], between characters. Its
 * direction kept to itself: a right-to-left override in it would turn the rest of the sentence around, and
 * right-to-left text would move the words beside it.
 */
fun inSentence(name: String): String {
    val one = name.replace(BIDI_CONTROLS, "").replace(Regex("""\s+"""), " ").trim()
    val cut = if (one.length > NAME_CHARS) one.substring(0, characters(one).preceding(NAME_CHARS)) + "…" else one
    return if (cut.codePoints().anyMatch(::isRightToLeft)) "\u2068$cut\u2069" else cut
}

/** Embeddings, overrides and isolates: they change the direction of what comes after them, also outside the name. */
private val BIDI_CONTROLS = Regex("[\u202A-\u202E\u2066-\u2069]")

private fun isRightToLeft(codePoint: Int) = Character.getDirectionality(codePoint).let {
    it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
}

/** The first character of [name], as on its badge: a whole emoji (🎺), not half of one. Empty for no name. */
fun initial(name: String): String {
    val trimmed = name.trim()
    val end = characters(trimmed).next()
    return if (end == BreakIterator.DONE) "" else trimmed.substring(0, end).uppercase()
}

/** Where the characters of [text] begin and end, as I see them: an emoji or a letter with its accent is one. */
private fun characters(text: String) = BreakIterator.getCharacterInstance().apply { setText(text) }
