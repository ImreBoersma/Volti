package nl.imreboersma.volti.ui.components

import java.text.BreakIterator

/**
 * The most lines a name from outside Volti takes (a Drive file or folder, a shared PDF): one with line breaks or
 * thousands of characters mustn't push the parts I need off the stand. The Rename dialogue shows the whole file name.
 */
const val NAME_LINES = 2

/** The most characters of a name from outside inside a sentence ("Bolero.pdf wasn't imported: …"). */
const val NAME_CHARS = 80

/** A name from outside as part of a sentence: on one line, and cut off after [NAME_CHARS], between characters. */
fun inSentence(name: String): String = name.replace(Regex("""\s+"""), " ").trim().let {
    if (it.length > NAME_CHARS) it.substring(0, characters(it).preceding(NAME_CHARS)) + "…" else it
}

/** The first character of [name], as on its badge: a whole emoji (🎺), not half of one. Empty for no name. */
fun initial(name: String): String {
    val trimmed = name.trim()
    val end = characters(trimmed).next()
    return if (end == BreakIterator.DONE) "" else trimmed.substring(0, end).uppercase()
}

/** Where the characters of [text] begin and end, as I see them: an emoji or a letter with its accent is one. */
private fun characters(text: String) = BreakIterator.getCharacterInstance().apply { setText(text) }
