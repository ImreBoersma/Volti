package nl.imreboersma.volti.annotate

import nl.imreboersma.volti.data.ToolbarTool
import org.junit.Assert.assertEquals
import org.junit.Test

/** #119: the tool that I start with, and that a second tap on a tool goes back to. */
class HomeToolTest {
    private fun home(tools: String, last: Tool = Tool.Stamp(Symbol.Fermata)) = ToolbarTool.of(tools).home(last)

    @Test
    fun thePenWhenIKeptIt() = assertEquals(Tool.Pen, home("UNDO,ERASER,PEN"))

    @Test
    fun withoutThePenTheFirstToolThatIKept() = assertEquals(Tool.Eraser, home("-PEN,UNDO,ERASER,TEXT"))

    @Test
    fun symbolsStartWithTheSymbolIStampedLast() = assertEquals(Tool.Stamp(Symbol.Fermata), home("-PEN,SYMBOLS,ERASER"))

    /** A jump that I did not choose would start at my first tap on the page. */
    @Test
    fun symbolsDoNotStartWithAJump() = assertEquals(Tool.Stamp(Symbol.Breath), home("-PEN,SYMBOLS", last = Tool.Jump))

    /** #120: of the symbols that I keep. A jump that I did not choose does not start, so with only the jump, the pen. */
    @Test
    fun symbolsStartWithASymbolThatIKeep() {
        val tools = ToolbarTool.of("-PEN,SYMBOLS")
        assertEquals(Tool.Stamp(Symbol.Flat), tools.home(Tool.Jump, listOf(Tool.Jump, Tool.Stamp(Symbol.Flat))))
        assertEquals(Tool.Pen, tools.home(Tool.Jump, listOf(Tool.Jump)))
    }

    /** The pen on the glass still writes. */
    @Test
    fun thePenWhenOnlyUndoOrNothingShows() {
        val hidden = "-PEN,-HIGHLIGHTER,-TEXT,-SYMBOLS,-ERASER"
        assertEquals(Tool.Pen, home("$hidden,UNDO"))
        assertEquals(Tool.Pen, home("$hidden,-UNDO"))
    }
}
