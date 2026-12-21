package nl.imreboersma.volti.data

import nl.imreboersma.volti.db.NameParts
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

    /** #126: a name from before, or a file name, in its pieces by the format. */
    @Test
    fun aNameSplitsByItsFormat() {
        val horn = "Hoorn 1"
        assertEquals(
            NameParts("Farandole", "Bizet", instrument = horn),
            NameFormat.COMPOSER_TITLE_PART.parts("Bizet - Farandole - Hoorn 1"),
        )
        assertEquals(
            "the title keeps its dashes",
            NameParts("L'Arlesienne - Farandole", "Bizet", instrument = horn),
            NameFormat.COMPOSER_TITLE_PART.parts("Bizet - L'Arlesienne - Farandole - Hoorn 1"),
        )
        assertEquals(
            NameParts("Farandole", instrument = horn),
            NameFormat.COMPOSER_TITLE_PART.parts("Farandole - Hoorn 1"),
        )
        assertEquals(NameParts("Farandole", instrument = horn), NameFormat.TITLE_PART.parts("Farandole - Hoorn 1"))
        assertEquals(
            NameParts("Farandole", "Bizet", instrument = horn),
            NameFormat.TITLE_COMPOSER_PART.parts("Farandole (Bizet) - Hoorn 1"),
        )
        assertEquals(
            "without a composer in brackets",
            NameParts("Farandole", instrument = horn),
            NameFormat.TITLE_COMPOSER_PART.parts("Farandole - Hoorn 1"),
        )
    }

    /** I open Rename and save without a change: my name stays as it was. */
    @Test
    fun aNameSplitAndJoinedAgainIsTheSame() {
        val names = listOf("Bizet - Farandole - Hoorn 1", "Farandole - Hoorn 1", "Farandole", "Bizet - Farandole")
        for (format in NameFormat.entries) {
            for (name in names + format.name(format.parts("Farandole (Bizet) - Hoorn 1"))) {
                assertEquals("$format: $name", name, format.name(format.parts(name)))
            }
        }
    }

    /** A name that does not fit stays whole as the title: nothing goes to a wrong place. */
    @Test
    fun aNameThatDoesNotFitIsTheTitle() {
        assertEquals(NameParts("Farandole"), NameFormat.COMPOSER_TITLE_PART.parts("Farandole"))
        assertEquals(
            "no instrument at the end",
            NameParts("Bizet - Farandole"),
            NameFormat.COMPOSER_TITLE_PART.parts("Bizet - Farandole"),
        )
    }

    @Test
    fun piecesMakeOneLine() {
        val parts = NameParts("Farandole", "Bizet", "Smith", "Hoorn 1")
        assertEquals("Bizet - Farandole - Hoorn 1", NameFormat.COMPOSER_TITLE_PART.name(parts))
        assertEquals(
            "Smith - Farandole",
            NameFormat.COMPOSER_TITLE_PART.name(NameParts("Farandole", arranger = "Smith")),
        )
    }
}
