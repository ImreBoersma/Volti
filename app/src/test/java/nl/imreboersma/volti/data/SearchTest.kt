package nl.imreboersma.volti.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    /** A file [name] in [folders], as an ensemble's search matches it. */
    private fun score(name: String, vararg folders: String) = (folders.toList() + name).map(::searchable)

    private fun matches(query: String, names: List<String>) = matchesWords(searchWords(query), names)

    @Test
    fun ignoresCaseAndAccents() {
        assertEquals("no case or accents to search by", "handel - messiah", searchable("Händel - Messiah"))
        assertTrue("found whatever the case", matches("HANDEL", score("Händel - Messiah.pdf")))
        assertTrue("found whatever the accent", matches("händel", score("Handel - Messiah.pdf")))
    }

    @Test
    fun everyWordMustAppearInTheNameOrAFolderOnTheWay() {
        val part = score("Viool 1.pdf", "Bach - Mass in B minor")
        assertTrue("both words found, one in the folder", matches("bach viool", part))
        assertTrue("found whatever the spaces and order", matches("  viool   bach ", part))
        assertFalse("cello is not there", matches("bach cello", part))
    }

    @Test
    fun anEmptyQueryMatchesNothing() {
        assertFalse("only spaces find nothing", matches("   ", score("Anything.pdf")))
    }

    @Test
    fun theSeparatorBetweenNamesMatchesNothing() {
        assertFalse("a slash alone finds nothing", matches("/", score("Viool 1.pdf", "Bach")))
        assertFalse(
            "one word across names finds nothing",
            matches("bach/viool", score("Viool 1.pdf", "Bach")), // One word that only exists across names.
        )
        assertTrue(
            "two words, each in a name, found",
            matches("bach viool", score("Viool 1.pdf", "Bach")), // Two words, each in a name.
        )
    }
}
