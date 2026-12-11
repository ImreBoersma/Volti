package nl.imreboersma.volti.data

import nl.imreboersma.volti.data.ToolbarTool.ERASER
import nl.imreboersma.volti.data.ToolbarTool.HIGHLIGHTER
import nl.imreboersma.volti.data.ToolbarTool.PEN
import nl.imreboersma.volti.data.ToolbarTool.SYMBOLS
import nl.imreboersma.volti.data.ToolbarTool.TEXT
import nl.imreboersma.volti.data.ToolbarTool.UNDO
import org.junit.Assert.assertEquals
import org.junit.Test

/** #119: the tools of the toolbar in my order, each shown or hidden. */
class ToolbarToolsTest {
    private val standard = ToolbarTool.entries.map { ToolChoice(it) }

    @Test
    fun nothingStoredIsEveryToolInTheStandardOrder() = assertEquals(standard, ToolbarTool.of(null))

    @Test
    fun myOrderAndWhatIHidComeBack() {
        val mine = listOf(
            ToolChoice(UNDO),
            ToolChoice(PEN),
            ToolChoice(TEXT, shown = false),
            ToolChoice(HIGHLIGHTER),
            ToolChoice(SYMBOLS, shown = false),
            ToolChoice(ERASER),
        )
        assertEquals("UNDO,PEN,-TEXT,HIGHLIGHTER,-SYMBOLS,ERASER", mine.stored())
        assertEquals(mine, ToolbarTool.of(mine.stored()))
    }

    /** From a newer Volti, or a broken backup. A tool that the text does not have shows at the end. */
    @Test
    fun anUnknownToolIsLeftOutAndAMissingOneShowsAtTheEnd() = assertEquals(
        listOf(ToolChoice(ERASER, shown = false), ToolChoice(PEN)) +
            listOf(HIGHLIGHTER, TEXT, SYMBOLS, UNDO).map { ToolChoice(it) },
        ToolbarTool.of("-ERASER,METRONOME,PEN,PEN,,-"),
    )

    @Test
    fun aToolMovesOnePlace() {
        assertEquals(listOf(HIGHLIGHTER, PEN), standard.moved(HIGHLIGHTER, -1).take(2).map { it.tool })
        assertEquals(listOf(HIGHLIGHTER, PEN), standard.moved(PEN, 1).take(2).map { it.tool })
        assertEquals("the first stays first", standard, standard.moved(PEN, -1))
        assertEquals("the last stays last", standard, standard.moved(UNDO, 1))
    }
}
