package nl.imreboersma.volti.data

import kotlin.math.abs

/**
 * One line of text on a page. [left], [top], [height] and [width] are fractions of the page; [height] shows how large
 * it is.
 */
data class TextLine(val text: String, val left: Float, val top: Float, val height: Float, val width: Float)

/** What the first page of a part says about it. Null: the page does not say it, or Volti cannot find it. */
data class Credits(
    val composer: String? = null,
    val arranger: String? = null,
    val artist: String? = null,
    val title: String? = null,
    val part: String? = null,
)

/** The most lines that the renderer gives back for one page. A first page has its credits near the start. */
const val MAX_TEXT_LINES = 60

/** A longer line is a sentence (a footnote, a copyright), not a name. */
const val MAX_LINE_LENGTH = 80

/** The values for each line in the renderer's reply: left, top, height and width. */
const val TEXT_LINE_VALUES = 4

/**
 * The lines of a page from the renderer, which parses untrusted files and may be compromised. A line that is not on
 * the page, too long, or has no letters is dropped, and so are control characters. Thus no line can make the parser
 * slow, or put a hidden character in a name.
 */
fun checkText(lines: Array<out String?>?, boxes: FloatArray?): List<TextLine> {
    if (lines == null || boxes == null) return emptyList()
    return lines.take(MAX_TEXT_LINES).mapIndexedNotNull { i, raw ->
        val at = i * TEXT_LINE_VALUES
        if (raw == null || raw.length > MAX_LINE_LENGTH || at + TEXT_LINE_VALUES > boxes.size) {
            return@mapIndexedNotNull null
        }
        val (left, top, height, width) = boxes.copyOfRange(at, at + TEXT_LINE_VALUES).toList()
        val text = raw.replace(Regex("""\s+"""), " ").replace(Regex("""[\p{Cc}\p{Cf}]"""), "").trim()
        TextLine(text, left, top, height, width).takeIf {
            text.length >= 2 && text.any(Char::isLetter) &&
                left in 0f..1f && top in 0f..1f && height > 0f && height <= 1f && width > 0f && width <= 1f
        }
    }
}

/** Credits are in the top of the first page, above the music. */
private const val HEADER = 0.3f

/** A title in the middle is larger than the other text in the middle, and than most text at the top, by this much. */
private const val TITLE_SIZE = 1.1f

/** A title at the side is larger than all other text at the top, by at least this much. */
private const val SIDE_TITLE_SIZE = 1.2f

/** A dynamic on the first staff ("mf", "p.") can be large, but a title has more letters: "Air", "Ode". */
private const val MIN_TITLE_LETTERS = 3

/** The title stands in the middle: its centre is at most this far from the centre of the page. */
private const val TITLE_OFF_CENTRE = 0.2f

/** A composer without a word before the name stands on the right half, as engravers put it. */
private const val RIGHT_HALF = 0.5f

private const val MAX_NAME_WORDS = 6

/** A name has a word of at least this many letters: "Bach", "Ravel", but not "mf" or "Op". */
private const val MIN_NAME_LETTERS = 3

private val ARRANGER = Regex(
    """^(arr(anged)?\.?|arrangement|bewerking|bew\.|orch(estrated)?\.?|trans(cribed)?\.?|transcriptie)""" +
        """(\s+(for|voor)\s+.+?(?=\s+(by|door)\s))?(\s+(by|door))?\s*:?\s+(.+)""",
    RegexOption.IGNORE_CASE,
)
private val COMPOSER = Regex(
    """^(((words|lyrics|tekst)\s+(and|&|en)\s+)?(music|muziek)(\s+(and|&|en)\s+(words|lyrics|tekst))?""" +
        """(\s+(by|door))?|composed by|gecomponeerd door|componist|compositie|comp\.)\s*:?\s+(.+)""",
    RegexOption.IGNORE_CASE,
)
private val ARTIST = Regex("""^((as )?(performed|recorded) by|uitgevoerd door)\s*:?\s+(.+)""", RegexOption.IGNORE_CASE)

/** Text on a first page that is not a name: the writer of the words, a copyright, a tempo, a page number. */
private val NOT_A_NAME = Regex(
    """^(words|lyrics|tekst)( by)?\b(?!\s+(and|&|en)\s+(music|muziek))|©|\(c\)|copyright|all rights|=\s*\d""" +
        """|^tempo\b|^page\b|^pagina\b""",
    RegexOption.IGNORE_CASE,
)

/**
 * A stamp of a library or an orchestra, or the mark of a scan app, on a copy: "KOPIEREN VERBODEN", "Musidesk". It is
 * often as large as the title. The name of an orchestra on a stamp starts the line; "Bewerking voor harmonieorkest
 * door …" says who arranged it.
 */
private val STAMP = Regex(
    """kop(i)?eren verboden|copying (is )?(prohibited|not permitted)|do not copy|musidesk|biblio|afdeling""" +
        """|^harmonie\s*ork|^fanfare\s*(ork|korps)|^prov\.""",
    RegexOption.IGNORE_CASE,
)

/** Years after a name, "(1838-1875)", "(b. 1951)" or "1838 - 1875": they are not part of it. */
private val YEARS = Regex("""\s*(\([^()]*\d{4}[^()]*\)|\d{4}\s*[-–]\s*(\d{4})?)\s*$""")

/**
 * A line that looks like a name: each word starts with a capital, or is a particle as in "Jan de Haan". Thus a
 * dynamic ("mf"), a chord ("Gmaj7"), an opus or a grade on the first staff is not a composer.
 */
private fun looksLikeAName(text: String) = text.split(' ').let { words ->
    words.size <= MAX_NAME_WORDS && text.none(Char::isDigit) &&
        words.all { it.first().isUpperCase() || it in PARTICLES } && words.any {
            it.count(
                Char::isLetter,
            ) >= MIN_NAME_LETTERS
        }
}

private val PARTICLES = setOf("de", "van", "der", "den", "von", "la", "le", "di", "da", "du", "del", "ten", "ter")

private fun name(text: String) = text.replace(YEARS, "").trim().trimEnd(',', ':').takeIf { it.any(Char::isLetter) }

/** A line that ends in a label, with the name on the next line: "Words & Music by", "arranged for brass … by". */
private val LABEL_ALONE = Regex("""(^|\s)(by|door)\s*:?$|:$""", RegexOption.IGNORE_CASE)

/** How far below a label its name can be, in lines of the label's height. */
private const val NAME_BELOW = 3f

/** "by" or "door" alone on a line: it belongs to the line above, "arranged for brass quintet" / "by" / "the name". */
private val BARE_BY = Regex("""^(by|door)$""", RegexOption.IGNORE_CASE)

/**
 * Engravers often put a label on a line of its own and the name on the line below it. Such a label gets the name
 * below it that overlaps it, so that "Words & Music by" and "Rolf Løvland" read as one line. A bare "by" joins the
 * line above it first.
 */
private fun withNamesAfterLabels(lines: List<TextLine>): List<TextLine> {
    var all = lines.sortedWith(compareBy({ it.top }, { it.left }))
    while (true) {
        val joined = all.firstNotNullOfOrNull { line ->
            below(line, all)?.takeIf { BARE_BY.matches(it.text) || LABEL_ALONE.containsMatchIn(line.text) }
                ?.let { line to it }
        } ?: return all
        val (line, next) = joined
        val left = minOf(line.left, next.left)
        val both = line.copy(
            text = "${line.text} ${next.text}",
            left = left,
            width = maxOf(line.left + line.width, next.left + next.width) - left,
        )
        all = all.map { if (it === line) both else it }.filter { it !== next }
    }
}

/** The first line below [line], close to it, that overlaps it from side to side. */
private fun below(line: TextLine, all: List<TextLine>) = all.filter {
    it.top > line.top && it.top - line.top <= NAME_BELOW * line.height &&
        it.left < line.left + line.width && line.left < it.left + it.width
}.minByOrNull { it.top }

/** The number of a work, not of a part: "Horn Concerto No. 4", "Op. 107", "BWV 1068". */
private val WORK_NUMBER = Regex("""\b(no|nr|op|bwv|kv|k)\.?\s*\d+""", RegexOption.IGNORE_CASE)

/** An instrument with a number is a part ("trumpet/cornet 1 • Trompete/Kornett 1"), but "Gabriel's Oboe" is a title. */
private fun isAPart(text: String) = text.replace(WORK_NUMBER, "").let { rest ->
    rest.any(Char::isDigit) && partWords(rest).any { familyOf(it) != null }
}

/** A flat that OCR read as a dollar sign: "B$ TRUMPET". */
private val OCR_FLAT = Regex("""\b([BbEe])\$""")

/**
 * The part of music for a flexible band: "PART 2 Bb". The line under it lists the instruments that can play it. I play
 * the part by its number. OCR reads a 1 as a small i or l, and a flat as a dollar sign.
 */
private val FLEX_PART = Regex("""(part|partie|stimme)\s+([1-9]|(?-i:[il]))\s*[a-g]?[b$♭]?""", RegexOption.IGNORE_CASE)

/** The 1 of "PART 1" that OCR read as an i or an l. */
private val OCR_ONE = Regex("""(?<=\s)[il](?=\s|$)""")

/** A subtitle such as "Solo for Trumpet" names an instrument, but it is not the part. */
private val FOR = Regex("""\b(for|voor)\b""", RegexOption.IGNORE_CASE)

/**
 * The title: the largest line in the middle of the top that is not a part and has a word in it. A stamp or a dynamic
 * at the side can be as large. A title set at the side, as on some jazz charts, is larger than all other text. Not on
 * a [scan]: there a large word at the side is more often a stamp.
 */
private fun titleOf(free: List<TextLine>, top: List<TextLine>, scan: Boolean): TextLine? {
    val (middle, side) = free.filter {
        !isAPart(it.text) && it.text.count(Char::isLetter) >= MIN_TITLE_LETTERS && !it.text.endsWith('.')
    }.partition { abs(it.left + it.width / 2 - PAGE_CENTRE) <= TITLE_OFF_CENTRE + CENTRE_MARGIN }
    val centred = middle.maxByOrNull { it.height }?.takeIf { tallest ->
        val others = top.filter { it !== tallest }.map { it.height }.sorted()
        val median = others.getOrNull((others.size - 1) / 2) ?: return@takeIf false
        tallest.height >= median * TITLE_SIZE &&
            middle.all { it === tallest || tallest.height >= it.height * TITLE_SIZE }
    }
    return centred ?: side.maxByOrNull { it.height }?.takeIf { tallest ->
        !scan && top.size > 1 && top.all { it === tallest || tallest.height >= it.height * SIDE_TITLE_SIZE }
    }
}

private const val PAGE_CENTRE = 0.5f

/** For a centre at exactly the limit, as float sums are not exact. */
private const val CENTRE_MARGIN = 1e-4f

/**
 * Finds the composer, the arranger, the artist, the title and the part in the text of a first page. Words such as
 * "arr." or "Music by" say what a name is. Without them, the composer is a name at the top right, the title is the
 * largest line in the middle of the top (see [titleOf]), and the part is a line at the top that names an instrument,
 * the leftmost first. A short line "Part 2 Bb" at the side is the part before a line that names an instrument. [scan]: OCR read the page. A scan has stamps, so a single word in capitals at the right is a
 * place, not a composer, a full name comes first, and the title is in the middle.
 */
fun readCredits(lines: List<TextLine>, scan: Boolean = false): Credits {
    val top = withNamesAfterLabels(lines.filterNot { STAMP.containsMatchIn(it.text) })
        .filter { it.top < HEADER && !NOT_A_NAME.containsMatchIn(it.text) }
        .sortedWith(compareBy({ it.top }, { it.left }))
    val arranger = top.firstNotNullOfOrNull { ARRANGER.find(it.text)?.groupValues?.last()?.let(::name) }
    val labelled = top.firstNotNullOfOrNull { COMPOSER.find(it.text)?.groupValues?.last()?.let(::name) }
    val artist = top.firstNotNullOfOrNull { ARTIST.find(it.text)?.groupValues?.last()?.let(::name) }
    val free = top.filter { line -> listOf(ARRANGER, COMPOSER, ARTIST).none { it.containsMatchIn(line.text) } }
    val title = titleOf(free, top, scan)
    val (part, partLine) = partOf(free, title)
    val names = (free - setOfNotNull(title, partLine)).mapNotNull {
        name(it.text)?.takeIf { name ->
            it.left >= RIGHT_HALF && looksLikeAName(name) && (!scan || ' ' in name || name != name.uppercase())
        }
    }
    val composer = labelled ?: names.firstOrNull { !scan || ' ' in it } ?: names.firstOrNull()
    // OCR keeps the capitals of the print, and a title in capitals is not how I name a part. A band keeps its own:
    // "ABBA".
    val case: (String?) -> String? = { text -> if (scan) text?.let(::ocrCase) else text }
    return Credits(
        case(composer),
        case(arranger),
        case(artist),
        case(title?.text),
        part?.text?.replace(OCR_FLAT, "$1b"),
    )
}

/**
 * The part in [free], and the line it comes from. A short line "Part 2 Bb" at the side first, else the leftmost line
 * that names an instrument and is not the [title].
 */
private fun partOf(free: List<TextLine>, title: TextLine?): Pair<TextLine?, TextLine?> {
    // At the side: "Part I" in the middle under the title is a part of the work, not my part.
    val flexible = free.firstOrNull {
        it !== title && FLEX_PART.matches(it.text) && abs(it.left + it.width / 2 - PAGE_CENTRE) > TITLE_OFF_CENTRE
    }
    if (flexible != null) return flexible.copy(text = flexible.text.replace(OCR_ONE, "1")) to flexible
    val line = free.filter { it !== title && !FOR.containsMatchIn(it.text) && parseInstrument(it.text).family != null }
        .minByOrNull { it.left }
    return line to line
}
