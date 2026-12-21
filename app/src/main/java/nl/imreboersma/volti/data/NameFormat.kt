package nl.imreboersma.volti.data

import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.NameParts

/** How Rename puts together the name of a part from what the first page says. Chosen in Settings. */
enum class NameFormat {
    /** "Bizet - Farandole - Horn in F" */
    COMPOSER_TITLE_PART,

    /** "Farandole - Horn in F" */
    TITLE_PART,

    /** "Farandole (Bizet) - Horn in F" */
    TITLE_COMPOSER_PART,
    ;

    /**
     * The name, without what Volti did not find: no empty dashes or brackets. The composer's place has the composer,
     * else the artist, else the arranger.
     */
    fun name(credits: Credits): String {
        val by = credits.composer ?: credits.artist ?: credits.arranger
        val (title, part) = credits.title to credits.part
        val pieces = when (this) {
            COMPOSER_TITLE_PART -> listOf(by, title, part)
            TITLE_PART -> listOf(title, part)
            TITLE_COMPOSER_PART -> listOf(if (title != null && by != null) "$title ($by)" else title ?: by, part)
        }
        return pieces.filterNotNull().joinToString(" - ")
    }

    /** [parts] in one line, where one line is needed: the reader, a setlist, the search. */
    fun name(parts: NameParts) = name(
        Credits(composer = parts.composer, arranger = parts.arranger, title = parts.title, part = parts.instrument),
    )

    /**
     * The pieces of [name], a name in this format (#126). The last piece is the instrument only if it names one. A name
     * that does not fit the format stays whole as the title, so nothing of it goes to a wrong place.
     */
    fun parts(name: String): NameParts {
        val pieces = name.split(" - ").map(String::trim).filter(String::isNotEmpty)
        val instrument = pieces.lastOrNull()?.takeIf { pieces.size > 1 && parseInstrument(it).family != null }
            ?: return NameParts(name.trim())
        val rest = pieces.dropLast(1)
        val composed = when (this) {
            COMPOSER_TITLE_PART -> rest.takeIf { it.size > 1 }?.let { NameParts(it.drop(1).joinToString(" - "), it[0]) }

            TITLE_PART -> null

            TITLE_COMPOSER_PART -> BY.matchEntire(rest.joinToString(" - "))?.let {
                NameParts(it.groupValues[1].trim(), it.groupValues[2].trim())
            }
        }
        return (composed ?: NameParts(rest.joinToString(" - "))).copy(instrument = instrument)
    }

    companion object {
        /** The stored name of a format. An unknown name, from a newer Volti or a broken backup, is the default. */
        fun of(stored: String?): NameFormat = entries.firstOrNull { it.name == stored } ?: COMPOSER_TITLE_PART
    }
}

/** "Farandole (Bizet)": the title, and the composer in brackets at the end. */
private val BY = Regex("""(.+)\((.+)\)""")

/** The pieces of the name of [this], as a list shows them: mine from Rename, else its name split by [format]. */
fun EnsembleFile.nameParts(format: NameFormat): NameParts = parts ?: format.parts(shownName)
