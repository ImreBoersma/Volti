package nl.imreboersma.volti.ui.components

/**
 * The most lines a name from outside Volti takes (a Drive file or folder, a shared PDF): one with line breaks or
 * thousands of characters mustn't push the parts I need off the stand. The Rename dialogue shows the whole file name.
 */
const val NAME_LINES = 2

/** The most characters of a name from outside inside a sentence ("Bolero.pdf wasn't imported: …"). */
const val NAME_CHARS = 80

/** A name from outside as part of a sentence: on one line, and cut off after [NAME_CHARS]. */
fun inSentence(name: String): String =
    name.replace(Regex("""\s+"""), " ").trim().let { if (it.length > NAME_CHARS) it.take(NAME_CHARS - 1) + "…" else it }
