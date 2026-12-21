package nl.imreboersma.volti.annotate

import nl.imreboersma.volti.data.inOrder
import nl.imreboersma.volti.data.shown
import nl.imreboersma.volti.data.shownItems
import nl.imreboersma.volti.data.stored
import org.junit.Assert.assertEquals
import org.junit.Test

/** #120: the pen colours and the symbols that the toolbar shows, in my order. */
class MarkChoicesTest {
    @Test
    fun nothingStoredIsEveryColourAndSymbol() {
        assertEquals(PenColor.entries, colorsOf(null).shownItems())
        assertEquals(STAMP_TOOLS, stampsOf(null).shownItems())
    }

    @Test
    fun theJumpIsStoredByName() {
        val mine = stampsOf(null).shown(Tool.Jump, false).inOrder(listOf(Tool.Jump, Tool.Stamp(Symbol.F)))
        assertEquals("-Jump,F", mine.stored(::stampName).split(',').take(2).joinToString(","))
        assertEquals(mine, stampsOf(mine.stored(::stampName)))
    }

    /** From a broken backup: I keep at least one, so all show. */
    @Test
    fun noneShownIsAllShown() =
        assertEquals(PenColor.entries, colorsOf(PenColor.entries.joinToString(",") { "-" + it.name }).shownItems())

    @Test
    fun aDropPutsThemInMyOrderAndANewOneAtTheEnd() = assertEquals(
        listOf(PenColor.Red, PenColor.Black) + PenColor.entries.drop(2).filter { it != PenColor.Red },
        colorsOf(null).inOrder(listOf(PenColor.Red, PenColor.Black)).map { it.item },
    )
}
