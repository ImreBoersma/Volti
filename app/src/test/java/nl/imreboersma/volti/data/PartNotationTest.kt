package nl.imreboersma.volti.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PartNotationTest {
    private val english = mapOf(
        "horn" to "Horn",
        "clarinet" to "Clarinet",
        "saxophone" to "Saxophone",
        "alto" to "Alto",
        "bass" to "Bass",
        "trumpet" to "Trumpet",
        "flute" to "Flute",
    )
    private val dutch = mapOf("horn" to "Hoorn", "saxophone" to "Saxofoon", "alto" to "Alt")

    private fun en(part: String) = partNotation(part) { voice, family ->
        listOfNotNull(voice?.let(english::getValue), english.getValue(family)).joinToString(" ")
    }

    /** Dutch writes the voice and the instrument as one word. */
    private fun nl(part: String) = partNotation(part) { voice, family ->
        (voice?.let(dutch::getValue) ?: "") + dutch.getValue(family).let { if (voice != null) it.lowercase() else it }
    }

    @Test
    fun everySpellingOfAHornIsOne() {
        listOf("1st Horn in F", "Horn in F 1", "Hoorn 1 (F)", "F Hoorn 1", "Horn 1 in F", "1e hoorn in F", "Cor 1 F")
            .forEach { assertEquals(it, "F Horn 1", en(it)) }
    }

    @Test
    fun aFlatHasItsSign() {
        assertEquals("B♭ Clarinet 2", en("Clarinet in Bb 2"))
        assertEquals("B♭ Clarinet 2", en("2e Bes klarinet"))
        assertEquals("E♭ Alto Saxophone 2", en("Altsax 2 Es"))
        assertEquals("B♭ Bass Clarinet", en("Bass Clarinet in Bb"))
    }

    @Test
    fun withoutAKeyOrANumberThereIsNone() {
        assertEquals("Flute", en("Flute"))
        assertEquals("Trumpet 1/2", en("Trumpet 1-2"))
    }

    @Test
    fun theWordsAreInVoltisLanguage() {
        assertEquals("F Hoorn 1", nl("1st Horn in F"))
        assertEquals("E♭ Altsaxofoon", nl("Alto Sax in Eb"))
    }

    @Test
    fun whatTheRulesCannotSayStaysAsWritten() {
        assertEquals("Clarinet in A", en("Clarinet in A"))
        assertEquals("Timpani", en("Timpani"))
        assertEquals("Horn 1 solo", en("Horn 1 solo"))
        assertEquals("Conductor", en("Conductor"))
    }

    /** A doubling, a voice away from the instrument, two keys or a stray letter: the page knows better. */
    @Test
    fun whatTheNotationWouldLoseStaysAsWritten() {
        listOf(
            "Flute 1 & Piccolo", "Clarinet 3 / Bass Clarinet", "Alto Sax / Tenor Sax", "Flute / Alto Flute",
            "Piccolo / Flute 3", "Trombone 3 (Bass)", "Horn in E", "Horn in E 3", "Flauto 1 e 2", "2nd & 3rd Trumpet",
            "Horn in F/Eb", "Horn in F (alt. Eb)", "Trumpet 13",
        ).forEach { assertEquals(it, it, en(it)) }
    }

    @Test
    fun manyPartsInARowAreARange() {
        assertEquals("Horn 1-8", en("Horn 1-8"))
        assertEquals("Horn 3/4", en("Horn 3-4"))
    }
}
