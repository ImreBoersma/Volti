package nl.imreboersma.volti.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CreditsTest {
    private fun line(text: String, left: Float, top: Float, height: Float = 0.014f) =
        TextLine(text, left, top, height, width = text.length * 0.01f)

    /** A first page as engravers set it: the part top left, the title large in the middle, the names top right. */
    @Test
    fun readsAPartAsItIsEngraved() {
        val page = listOf(
            line("Horn in F 1", 0.07f, 0.06f),
            line("Farandole", 0.34f, 0.08f, height = 0.026f),
            line("Georges Bizet (1838-1875)", 0.76f, 0.13f),
            line("arr. J. Smith", 0.76f, 0.15f),
            line("Allegro vivo", 0.07f, 0.2f),
        )
        assertEquals(
            Credits(composer = "Georges Bizet", arranger = "J. Smith", title = "Farandole", part = "Horn in F 1"),
            readCredits(page),
        )
    }

    @Test
    fun wordsBeforeANameSayWhatItIs() {
        assertEquals(
            "Music by",
            "Ennio Morricone",
            readCredits(listOf(line("Music by Ennio Morricone", 0.1f, 0.1f))).composer,
        )
        assertEquals(
            "words and music",
            "Freddie Mercury",
            readCredits(listOf(line("Words and Music by Freddie Mercury", 0.6f, 0.1f))).composer,
        )
        assertEquals("Dutch", "Jan de Haan", readCredits(listOf(line("Muziek: Jan de Haan", 0.6f, 0.1f))).composer)
        assertEquals(
            "Dutch arranger",
            "Jan de Haan",
            readCredits(listOf(line("bew. Jan de Haan", 0.6f, 0.1f))).arranger,
        )
        assertEquals(
            "arranged by",
            "Jan de Haan",
            readCredits(listOf(line("Arranged by Jan de Haan", 0.6f, 0.1f))).arranger,
        )
        assertEquals("artist", "Queen", readCredits(listOf(line("As recorded by Queen", 0.6f, 0.1f))).artist)
    }

    @Test
    fun theWriterOfTheWordsIsNotTheComposer() {
        val page = listOf(line("Lyrics by Tim Rice", 0.7f, 0.1f), line("Andrew Lloyd Webber", 0.7f, 0.12f))
        assertEquals("Andrew Lloyd Webber", readCredits(page).composer)
    }

    @Test
    fun textBelowTheTopIsMusicNotCredits() {
        val page = listOf(line("Farandole", 0.3f, 0.05f, height = 0.03f), line("Horn in F", 0.7f, 0.5f))
        assertEquals(Credits(), readCredits(page.drop(1)))
        assertEquals("a part named in the music is not the part", null, readCredits(page).part)
    }

    @Test
    fun noLineLargerThanTheRestIsNoTitle() {
        val page = listOf(line("Horn in F", 0.07f, 0.06f), line("Bizet", 0.7f, 0.06f))
        assertEquals(Credits(composer = "Bizet", part = "Horn in F"), readCredits(page))
        assertEquals("one line alone", null, readCredits(page.take(1)).title)
    }

    @Test
    fun aCopyrightOrATempoIsNotAName() {
        val page = listOf(line("© 2019 by De Haske", 0.7f, 0.1f), line("Tempo = 120", 0.7f, 0.12f))
        assertEquals(Credits(), readCredits(page))
    }

    /** What the renderer sends is not trusted: a line off the page, too long, or with no letters is dropped. */
    @Test
    fun checkTextKeepsOnlyLinesOnThePage() {
        val lines = arrayOf("Farandole", "x".repeat(MAX_LINE_LENGTH + 1), "1875", "Off", "No box")
        val boxes =
            floatArrayOf(0.3f, 0.1f, 0.02f, 0.2f, 0f, 0f, 0.01f, 0.1f, 0f, 0f, 0.01f, 0.1f, 1.5f, 0f, 0.01f, 0.1f)
        assertEquals(listOf(TextLine("Farandole", 0.3f, 0.1f, 0.02f, 0.2f)), checkText(lines, boxes))
        assertEquals("nothing back", emptyList<TextLine>(), checkText(null, null))
        assertEquals(
            "a NaN place",
            emptyList<TextLine>(),
            checkText(arrayOf("Bizet"), floatArrayOf(Float.NaN, 0f, 0.01f, 0.1f)),
        )
    }

    @Test
    fun moreWaysToSayWhoWroteIt() {
        fun composer(text: String) = readCredits(listOf(line(text, 0.6f, 0.1f))).composer
        fun arranger(text: String) = readCredits(listOf(line(text, 0.6f, 0.1f))).arranger
        assertEquals("Alan Menken", composer("Music and Lyrics by Alan Menken"))
        assertEquals("Bob Marley", composer("Words & Music by Bob Marley"))
        assertEquals("Jan de Haan", composer("Componist: Jan de Haan"))
        assertEquals("Jan de Haan", arranger("Arranged for Concert Band by Jan de Haan"))
        assertEquals("Jan de Haan", arranger("Bewerking voor harmonie door Jan de Haan"))
        assertEquals("Jan de Haan", arranger("Transcribed by Jan de Haan"))
        assertEquals("Jan de Haan", composer("Music by Jan de Haan (b. 1951)"))
        assertEquals("Jan de Haan", composer("Music by Jan de Haan 1951-"))
    }

    @Test
    fun aTitleThatStartsWithByIsATitle() {
        val page = listOf(line("By the Rivers of Babylon", 0.3f, 0.08f, height = 0.03f), line("Boney M.", 0.7f, 0.12f))
        assertEquals(Credits(composer = "Boney M.", title = "By the Rivers of Babylon"), readCredits(page))
    }

    /** The first staff can reach into the top: a dynamic, a chord, an opus number is not a composer. */
    @Test
    fun textOfTheFirstStaffIsNotAComposer() {
        val page = listOf("mf", "rit.", "Gmaj7", "Op. 46", "Grade 3").map { line(it, 0.7f, 0.25f) }
        assertEquals(null, readCredits(page).composer)
    }

    /** The renderer gives the text in the order of the file, not of the page. */
    @Test
    fun theOrderOfThePageCountsNotTheOrderOfTheFile() {
        val page = listOf(
            line("Jan Smit", 0.7f, 0.2f),
            line("Farandole", 0.3f, 0.05f, 0.03f),
            line("Georges Bizet", 0.7f, 0.1f),
        )
        assertEquals("Georges Bizet", readCredits(page).composer)
    }

    @Test
    fun aSubtitleWithAnInstrumentIsNotThePart() {
        val page = listOf(
            line("Concertino", 0.3f, 0.05f, height = 0.03f),
            line("Solo for Trumpet", 0.35f, 0.09f),
            line("Trumpet in Bb", 0.07f, 0.12f),
        )
        assertEquals("Trumpet in Bb", readCredits(page).part)
    }

    @Test
    fun aBrokenReplyGivesNoLines() {
        assertEquals(
            "a null line",
            emptyList<TextLine>(),
            checkText(arrayOf(null), floatArrayOf(0.1f, 0.1f, 0.01f, 0.1f)),
        )
        assertEquals("too few boxes", emptyList<TextLine>(), checkText(arrayOf("Bizet"), floatArrayOf(0.1f)))
        val long = "Bizet " + " ".repeat(MAX_LINE_LENGTH)
        assertEquals(
            "long before the spaces close up",
            emptyList<TextLine>(),
            checkText(arrayOf(long), floatArrayOf(0.1f, 0.1f, 0.01f, 0.1f)),
        )
        assertEquals(
            "hidden characters go",
            "Bizet",
            checkText(arrayOf("Bi‮ze\u0000t"), floatArrayOf(0.1f, 0.1f, 0.01f, 0.1f)).single().text,
        )
    }

    /** A label on a line of its own takes the name on the line below it, as several scanned parts set it. */
    @Test
    fun aLabelAloneTakesTheNameBelowIt() {
        val page = listOf(
            line("You Raise Me Up", 0.28f, 0.08f, height = 0.03f),
            line("Words & Music by", 0.73f, 0.07f),
            line("Rolf Løvland & Brendan Graham", 0.66f, 0.085f),
            line("arranged by Martin Scharnagl", 0.66f, 0.1f),
            line("Part 4 in F", 0.05f, 0.08f),
            line("Horn 1", 0.05f, 0.095f),
        )
        assertEquals(
            Credits(
                composer = "Rolf Løvland & Brendan Graham",
                arranger = "Martin Scharnagl",
                title = "You Raise Me Up",
                part = "Horn 1",
            ),
            readCredits(page),
        )
        val arranged = listOf(
            line("arranged for brass quintet with optional keyboard", 0.15f, 0.12f),
            line("by", 0.45f, 0.14f),
            line("Luther Henderson", 0.36f, 0.16f),
        )
        assertEquals("Luther Henderson", readCredits(arranged).arranger)
    }

    /**
     * A scanned copy has stamps: of the library, of the orchestra, of the scan app. They are as large as the title or
     * larger, and they stand at the side or anywhere. The title stands in the middle, and a stamp is never a name.
     */
    @Test
    fun aStampIsNotATitleOrAName() {
        val page = listOf(
            line("KOPIEREN VERBODEN", 0.5f, 0.0f, height = 0.031f),
            line("Musidesk", 0.75f, 0.01f, height = 0.045f),
            line("Farandole", 0.45f, 0.04f, height = 0.03f),
            line("Bb Trumpet 1", 0.03f, 0.02f),
            line("Georges Bizet", 0.79f, 0.023f),
            line("HARMONIE ORKEST", 0.75f, 0.05f, height = 0.027f),
            line("p.", 0.45f, 0.15f, height = 0.035f),
        )
        assertEquals(
            Credits(composer = "Georges Bizet", title = "Farandole", part = "Bb Trumpet 1"),
            readCredits(page),
        )
    }

    /**
     * On a scan, a place on a stamp is one word in capitals, and a full name comes before it. An engraved PDF has no
     * stamps: there "MOZART" is the composer, and the first name at the right counts.
     */
    @Test
    fun aPlaceInCapitalsIsNotTheComposerOfAScan() {
        val title = line("Farandole", 0.45f, 0.04f, height = 0.03f)
        assertEquals(null, readCredits(listOf(title, line("ARNHEM", 0.8f, 0.06f)), scan = true).composer)
        assertEquals("MOZART", readCredits(listOf(title, line("MOZART", 0.8f, 0.06f))).composer)
        assertEquals("Bizet", readCredits(listOf(title, line("Bizet", 0.8f, 0.06f)), scan = true).composer)
        val holland = listOf(title, line("Holland", 0.8f, 0.03f), line("Georges Bizet", 0.8f, 0.06f))
        assertEquals("Georges Bizet", readCredits(holland, scan = true).composer)
        val band = listOf(title, line("Bizet", 0.8f, 0.03f), line("Concert Band", 0.8f, 0.06f))
        assertEquals("Bizet", readCredits(band).composer)
    }

    /** A second line of parts in the middle is not the title, but an instrument in a title is. */
    @Test
    fun aLineOfPartsIsNotTheTitle() {
        val parts = listOf(
            line("trumpet/cornet 1 • Trompete/Kornett 1", 0.3f, 0.0f, height = 0.019f),
            line("trompette/cornet 1 • trompet/cornet 1", 0.3f, 0.02f, height = 0.022f),
        )
        assertEquals(null, readCredits(parts).title)
        val oboe = listOf(line("GABRIEL'S OBOE", 0.42f, 0.04f, height = 0.038f), line("Trumpet 1", 0.05f, 0.09f))
        assertEquals("GABRIEL'S OBOE", readCredits(oboe).title)
        val concerto = listOf(line("Horn Concerto No. 4", 0.4f, 0.04f, height = 0.03f), line("Horn in F", 0.05f, 0.09f))
        assertEquals(Credits(title = "Horn Concerto No. 4", part = "Horn in F"), readCredits(concerto))
    }

    /** A part for a flexible band says its voice, with the instruments that can play it under it (#113). */
    @Test
    fun aFlexiblePartIsItsVoice() {
        val page = listOf(
            line("CHORALE", 0.4f, 0.03f, height = 0.03f),
            line("PART 2 Bb", 0.03f, 0.05f),
            line("Clarinet, Trumpet, Flugel Horn", 0.03f, 0.08f),
        )
        assertEquals("PART 2 Bb", readCredits(page, scan = true).part)
        val one = listOf(line("CHORALE", 0.4f, 0.03f, height = 0.03f), line("PART i Bb", 0.03f, 0.05f))
        assertEquals("OCR reads the 1 as an i", "PART 1 Bb", readCredits(one, scan = true).part)
        val show = listOf(line("Part of the Show", 0.4f, 0.03f, height = 0.03f), line("Horn 1", 0.05f, 0.09f))
        assertEquals("Horn 1", readCredits(show).part)
        val flat = listOf(line("CHORALE", 0.4f, 0.03f, height = 0.03f), line("PART 2 B$", 0.03f, 0.05f))
        assertEquals("PART 2 Bb", readCredits(flat, scan = true).part)
        val oratorio = listOf(
            line("MESSIAH", 0.4f, 0.03f, height = 0.03f),
            line("Part I", 0.47f, 0.07f),
            line("Violin I", 0.05f, 0.09f),
        )
        assertEquals("a part of the work in the middle is not my part", "Violin I", readCredits(oratorio).part)
    }

    /** OCR reads a flat as a dollar sign. The part gets its flat back. */
    @Test
    fun aFlatReadAsADollarIsAFlat() {
        val page = listOf(line("Farandole", 0.45f, 0.04f, height = 0.03f), line("1st B$ TRUMPET", 0.05f, 0.09f))
        assertEquals("1st Bb TRUMPET", readCredits(page, scan = true).part)
    }

    /** #113: OCR keeps the capitals of the print. A scan gets the capitals of a title and a name, a PDF keeps its own. */
    @Test
    fun aScanInCapitalsGetsTheCaseOfATitle() {
        val page = listOf(
            line("DANSE MACABRE", 0.4f, 0.03f, height = 0.03f),
            line("CAMILLE SAINT-SAËNS", 0.7f, 0.06f),
            line("arr. JAN DE VRIES", 0.7f, 0.08f),
            line("Horn 1", 0.05f, 0.09f),
        )
        assertEquals(
            Credits(
                composer = "Camille Saint-Saëns",
                arranger = "Jan de Vries",
                title = "Danse Macabre",
                part = "Horn 1",
            ),
            readCredits(page, scan = true),
        )
        assertEquals("DANSE MACABRE", readCredits(page).title)
    }

    /** A large word at the side that is not a known stamp is not the title. A small word in the middle is not either. */
    @Test
    fun theTitleIsTheLargeLineInTheMiddle() {
        val page = listOf(
            line("ARNHEM", 0.8f, 0.03f, height = 0.028f),
            line("St. Florian Choral", 0.4f, 0.01f, height = 0.025f),
            line("Horn 1", 0.05f, 0.02f),
        )
        assertEquals("St. Florian Choral", readCredits(page, scan = true).title)
        val tutti = listOf(line("Horn in F 1", 0.07f, 0.06f), line("Bizet", 0.7f, 0.06f), line("Tutti", 0.45f, 0.25f))
        assertEquals(null, readCredits(tutti).title)
    }

    /** A title at the left, as on some jazz charts, when it is larger than all other text. A short title is a title. */
    @Test
    fun aTitleAtTheSideOrAShortTitle() {
        val left = listOf(line("Take the A Train", 0.05f, 0.05f, height = 0.03f), line("Billy Strayhorn", 0.75f, 0.06f))
        assertEquals("Take the A Train", readCredits(left).title)
        val stamp = listOf(line("ARNHEM", 0.8f, 0.01f, height = 0.03f), line("Horn 1", 0.05f, 0.05f))
        assertEquals("on a scan, a large word at the side is a stamp", null, readCredits(stamp, scan = true).title)
        val air = listOf(line("Air", 0.48f, 0.04f, height = 0.03f), line("Trumpet 1", 0.05f, 0.09f))
        assertEquals("Air", readCredits(air).title)
    }

    /** "Bewerking voor harmonieorkest" is who arranged it, not the stamp of an orchestra. */
    @Test
    fun anArrangementForAnOrchestraIsNotAStamp() {
        val page = listOf(line("Bewerking voor harmonieorkest door Jan de Haan", 0.6f, 0.1f))
        assertEquals("Jan de Haan", readCredits(page).arranger)
    }
}
