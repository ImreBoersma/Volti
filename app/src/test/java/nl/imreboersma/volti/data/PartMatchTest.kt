package nl.imreboersma.volti.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PartMatchTest {
    private val horn1 = parseInstrument("F Horn 1")

    private fun mine(name: String, me: Instrument = horn1, folders: List<String> = emptyList()) =
        looksLikeMyPart(me, name, folders)

    @Test
    fun readsWhatIPlay() {
        assertEquals("F Horn 1: a horn in F, part 1", Instrument("horn", null, "f", setOf(1), listOf("horn")), horn1)
        assertEquals("the key of a Bb clarinet", "bb", parseInstrument("Bb clarinet 2").key)
        assertEquals("a clarinet, whatever its key", "clarinet", parseInstrument("Bb clarinet 2").family)
        assertEquals("part 2", setOf(2), parseInstrument("Bb clarinet 2").parts)
        assertEquals("the voice of an alto sax", "alto", parseInstrument("Alto sax").voice)
        assertEquals("no part number: every part", emptySet<Int>(), parseInstrument("Alto sax").parts)
    }

    /** A horn folder from a real orchestra, as it was on 2026-11-26. */
    @Test
    fun aRealHornFolderForHorn1() {
        val yes = listOf(
            "A Collection of Chorales - F-hoorn 1.pdf",
            "Cassiopeia - F-hoorn 1.pdf",
            "GulliversTravels - hoorn13.pdf", // Horns 1 and 3.
            "Happy - F-hoorn 1.pdf",
            "Inspecteur Gadget French Horn 1 in F.pdf",
            "Invocation-hoorn12.pdf",
            "Mas que Nada - F-hoorn 1-2.pdf",
            "Sint-medley Rock & Roll - Hoorn in F.pdf", // One part for all horns.
            "Spirit of Independence_Hoorn F 1_2.pdf",
            "The Wind in the Willows - F-hoorn 1-3.pdf",
        )
        val no = listOf(
            "A Collection of Chorales - F-hoorn 2.pdf",
            "Cassiopeia - F-hoorn 3.pdf",
            "Despacito-euphonium.pdf",
            "Despacito-hoorn2.pdf",
            "GulliversTravels - hoorn24.pdf",
            "Inspecteur Gadget French Horn 2 in F.pdf",
            "Invocation-hoorn34.pdf",
            "Mas que Nada - F-hoorn 3-4.pdf",
            "Sinterklaas wie kent hem niet - F-hoorn 2-3.pdf",
        )
        yes.forEach { assertTrue(it, mine(it)) }
        no.forEach { assertFalse(it, mine(it)) }
    }

    @Test
    fun wordsAreMatchedWhole() {
        assertFalse("a flugelhorn is no horn", mine("Concerto - Flugelhorn 1.pdf"))
        assertFalse("a hornpipe is no horn", mine("Hornpipe - Trumpet 1.pdf"))
        assertTrue("Hn. is a horn", mine("March - Hn. 1.pdf"))
    }

    /** A date and time in a file name ("Hoorn_1_20231205143022") is too long to be a part number. It is not one. */
    @Test
    fun aNumberTooLongForAPartIsNone() {
        assertEquals("part 1, the date after it none", setOf(1), parseInstrument("Hoorn_1_20231205143022").parts)
        assertTrue("so part 1 is mine", mine("Hoorn_1_20231205143022.pdf"))
        assertEquals("not an ordinal either", emptySet<Int>(), parseInstrument("99999999999e hoorn").parts)
        assertEquals("nor without an instrument", emptySet<Int>(), parseInstrument("Solo 99999999999").parts)
    }

    /** After a dash, only a part number ends a range. A year or a date there belongs to the title. */
    @Test
    fun aRangeEndsAtAPartNumber() {
        assertEquals("1 to 3", setOf(1, 2, 3), parseInstrument("Hoorn 1-3").parts)
        assertEquals("1 to 3, spaced", setOf(1, 2, 3), parseInstrument("Hoorn 1 - 3").parts)
        assertEquals("a year after the dash", setOf(1), parseInstrument("Hoorn 1 - 1812 Ouverture").parts)
        assertEquals("a date after the dash", setOf(1), parseInstrument("Hoorn 1 - 20240312").parts)
        assertEquals("a lower number after the dash", setOf(2), parseInstrument("Hoorn 2 - 1 Allegro").parts)
        assertEquals("a movement in Roman numerals", setOf(1), parseInstrument("Hoorn 1 - II Andante").parts)
        assertEquals("I to III", setOf(1, 2, 3), parseInstrument("Corno I - III").parts)
        assertFalse(
            "a part 1 with a year isn't everyone's",
            mine("Hoorn 1 - 1812 Ouverture.pdf", parseInstrument("Horn 3")),
        )
    }

    @Test
    fun numbersInTheTitleDontCount() {
        assertTrue("1812 is the title, part 1 mine", mine("1812 Overture - Horn in F 1.pdf"))
        assertFalse("Symphony 1 is the title, part 2 not mine", mine("Symphony 1 - Horn 2.pdf"))
    }

    @Test
    fun aFolderCanSayTheInstrument() {
        assertTrue("in the horn folder: mine", mine("Despacito.pdf", folders = listOf("Hoorn")))
        assertFalse("in the clarinet folder: not mine", mine("Despacito.pdf", folders = listOf("Klarinet")))
    }

    @Test
    fun voicesMustAgreeWhenBothSayOne() {
        val alto = parseInstrument("Alto sax")
        assertTrue("an alto sax 1 is mine", mine("Pennsylvania 6-5000 - Alto Sax 1.pdf", alto))
        assertTrue("an altsax is mine", mine("Pennsylvania 6-5000 - Altsax.pdf", alto))
        assertFalse("a tenor sax is not mine", mine("Pennsylvania 6-5000 - Tenor Sax.pdf", alto))
        assertTrue("a sax of no voice is mine", mine("Pennsylvania 6-5000 - Saxofoon.pdf", alto))
    }

    @Test
    fun romanNumeralsAndOrdinalsArePartNumbers() {
        assertTrue("corno I is part 1", mine("Symphonie 5 - Corno I in F.pdf"))
        assertFalse("corno II is part 2", mine("Symphonie 5 - Corno II in F.pdf"))
        assertFalse("horn III is part 3", mine("Symphonie 5 - Horn III.pdf"))
        assertTrue("1e hoorn is part 1", mine("Wilhelmus - 1e Hoorn.pdf"))
        assertFalse("2e hoorn is part 2", mine("Wilhelmus - 2e Hoorn.pdf"))
        assertFalse("2nd horn is part 2", mine("Wilhelmus - 2nd Horn.pdf"))
    }

    @Test
    fun aVersionAfterThePartNumberIsNoPart() {
        assertEquals("Hoorn 1 v2: part 1 only", setOf(1), signals(horn1, "Bolero - Hoorn 1 v2.pdf", emptyList())?.parts)
        assertEquals("Hoorn V is still part 5", setOf(5), signals(horn1, "Bolero - Hoorn V.pdf", emptyList())?.parts)
        // A Roman part number, then a number in the title. It is still that part.
        assertTrue("corno I is mine", mine("Bolero - Corno I 2. Allegro.pdf"))
        assertFalse("hoorn II isn't", mine("Bolero - Hoorn II 2024.pdf"))
    }

    @Test
    fun anotherKeyIsAnotherInstrument() {
        assertFalse("a horn in Eb is not mine", mine("Mars - Es hoorn 1.pdf")) // A fanfare's alto horn, not mine.
        assertTrue("a horn in F is mine", mine("Mars - Hoorn in F 1.pdf"))
        val clarinet = parseInstrument("Bb clarinet 1")
        assertTrue("a Bb clarinet is mine", mine("Mars - Bb Klarinet 1.pdf", clarinet))
        assertTrue("a clarinet of no key is mine", mine("Mars - Klarinet 1.pdf", clarinet))
        assertFalse("an Eb clarinet is not mine", mine("Mars - Es Klarinet 1.pdf", clarinet))
    }

    @Test
    fun aVoiceIDidntNameIsAnotherInstrument() {
        val clarinet = parseInstrument("Bb clarinet 1")
        assertFalse("a bass clarinet is not mine", mine("Mars - Bas Klarinet.pdf", clarinet))
        assertFalse("an alto clarinet is not mine", mine("Mars - Alto Clarinet.pdf", clarinet))
    }

    @Test
    fun theVoiceIsReadNextToTheInstrumentNotInTheTitle() {
        val tenor = parseInstrument("Tenor sax")
        assertTrue("Alto in the title: the tenor sax is mine", mine("Alto Blues - Tenor Sax.pdf", tenor))
        assertFalse("Tenor in the title: the alto sax is not mine", mine("Tenor Madness - Alto Sax.pdf", tenor))
    }

    @Test
    fun anInstrumentVoltiDoesntKnowMatchesByItsWords() {
        val me = parseInstrument("Doedelzak 1")
        assertTrue("a part for my doedelzak", mine("Amazing Grace - Doedelzak.pdf", me))
        assertFalse("a flute part is not mine", mine("Amazing Grace - Fluit.pdf", me))
    }
}
