package nl.imreboersma.volti.data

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

    companion object {
        /** The stored name of a format. An unknown name, from a newer Volti or a broken backup, is the default. */
        fun of(stored: String?): NameFormat = entries.firstOrNull { it.name == stored } ?: COMPOSER_TITLE_PART
    }
}
