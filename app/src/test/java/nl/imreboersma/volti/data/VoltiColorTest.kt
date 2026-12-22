package nl.imreboersma.volti.data

import nl.imreboersma.volti.annotate.PenColor
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.shownColor
import org.junit.Assert.assertEquals
import org.junit.Test

class VoltiColorTest {
    private fun ensemble(id: Long, color: String? = null) = Ensemble(
        id = id,
        name = "E$id",
        instrument = "Hoorn",
        color = color,
    )

    @Test
    fun aNewEnsembleGetsTheNextColorInLine() {
        assertEquals(
            listOf(VoltiColor.Blue, VoltiColor.Ochre, VoltiColor.Green, VoltiColor.Purple, VoltiColor.Blue),
            (1L..5L).map { ensemble(it).shownColor },
        )
    }

    @Test
    fun theColorIChoseIsKept() = assertEquals(VoltiColor.Green, ensemble(1, "Green").shownColor)

    @Test
    fun aColorAnEnsembleCantHaveIsTheNextInLineInstead() = assertEquals(VoltiColor.Blue, ensemble(1, "Red").shownColor)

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
