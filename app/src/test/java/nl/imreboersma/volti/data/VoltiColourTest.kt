package nl.imreboersma.volti.data

import nl.imreboersma.volti.annotate.PenColor
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.shownColour
import org.junit.Assert.assertEquals
import org.junit.Test

class VoltiColourTest {
    private fun ensemble(id: Long, colour: String? = null) = Ensemble(
        id = id,
        name = "E$id",
        instrument = "Hoorn",
        colour = colour,
    )

    @Test
    fun aNewEnsembleGetsTheNextColourInLine() {
        assertEquals(
            listOf(VoltiColour.Blue, VoltiColour.Ochre, VoltiColour.Green, VoltiColour.Purple, VoltiColour.Blue),
            (1L..5L).map { ensemble(it).shownColour },
        )
    }

    @Test
    fun theColourIChoseIsKept() = assertEquals(VoltiColour.Green, ensemble(1, "Green").shownColour)

    @Test
    fun aColourAnEnsembleCantHaveIsTheNextInLineInstead() =
        assertEquals(VoltiColour.Blue, ensemble(1, "Red").shownColour)

    /** Marks store their colour as ARGB. A pen colour's value must never change, or old marks lose their name. */
    @Test
    fun thePensKeepTheirValues() {
        assertEquals(
            listOf(
                0xFF0F0F0F,
                0xFFC83823,
                0xFF2568BA,
                0xFF2E7D32,
                0xFFC45100,
                0xFF6A1B9A,
                0xFF7A5600,
            ).map { it.toInt() },
            PenColor.entries.map { it.argb },
        )
    }
}
