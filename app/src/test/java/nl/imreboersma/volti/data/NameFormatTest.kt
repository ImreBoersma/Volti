package nl.imreboersma.volti.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NameFormatTest {
    private val all = Credits(composer = "Bizet", arranger = "Smith", title = "Farandole", part = "Horn in F")

    @Test
    fun eachFormat() {
        assertEquals("Bizet - Farandole - Horn in F", NameFormat.COMPOSER_TITLE_PART.name(all))
        assertEquals("Farandole - Horn in F", NameFormat.TITLE_PART.name(all))
        assertEquals("Farandole (Bizet) - Horn in F", NameFormat.TITLE_COMPOSER_PART.name(all))
    }

    @Test
    fun whatVoltiDidNotFindLeavesNoEmptyDashes() {
        val noTitle = all.copy(title = null)
        assertEquals("Bizet - Horn in F", NameFormat.COMPOSER_TITLE_PART.name(noTitle))
        assertEquals("Horn in F", NameFormat.TITLE_PART.name(noTitle))
        assertEquals("no brackets round nothing", "Bizet - Horn in F", NameFormat.TITLE_COMPOSER_PART.name(noTitle))
        assertEquals("Farandole", NameFormat.TITLE_COMPOSER_PART.name(Credits(title = "Farandole")))
        assertEquals("", NameFormat.COMPOSER_TITLE_PART.name(Credits()))
    }

    @Test
    fun withoutAComposerTheArtistOrTheArrangerTakesItsPlace() {
        val song = Credits(artist = "Queen", arranger = "Smith", title = "Bohemian Rhapsody")
        assertEquals("Queen - Bohemian Rhapsody", NameFormat.COMPOSER_TITLE_PART.name(song))
        assertEquals("Smith - Bohemian Rhapsody", NameFormat.COMPOSER_TITLE_PART.name(song.copy(artist = null)))
    }

    @Test
    fun anUnknownStoredFormatIsTheDefault() {
        assertEquals(NameFormat.TITLE_PART, NameFormat.of("TITLE_PART"))
        assertEquals(NameFormat.COMPOSER_TITLE_PART, NameFormat.of("FROM_A_NEWER_VOLTI"))
        assertEquals(NameFormat.COMPOSER_TITLE_PART, NameFormat.of(null))
    }
}
