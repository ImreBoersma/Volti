package nl.imreboersma.volti.annotate

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowColumn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.ToolbarTool
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.components.iconGlyph

/** The pen [colours] that I keep, open beside the toolbar when I choose one. */
@Composable
internal fun ColourChooser(color: PenColor, colors: List<PenColor>, onPick: (PenColor) -> Unit, modifier: Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(Space.s1),
        modifier = modifier.selectableGroup().horizontalScroll(rememberScrollState()).padding(Space.s2),
    ) {
        colors.forEach { pen ->
            val picked = color == pen
            val label = stringResource(pen.label)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(TouchTarget)
                    .clip(CircleShape)
                    .clickable(role = Role.RadioButton) { onPick(pen) }
                    .semantics {
                        contentDescription = label
                        selected = picked
                    },
            ) { Swatch(pen, picked) }
        }
    }
}

/**
 * The toolbar itself: the [tools] that I kept, in my order (#119), and Done last. A row at the bottom, a column at a
 * side ([upright]).
 */
@Composable
internal fun Toolbar(
    viewModel: AnnotationViewModel,
    tools: List<ToolbarTool>,
    state: ToolState,
    onOpen: (Choosing) -> Unit,
    modifier: Modifier,
    upright: Boolean = false,
) {
    Flow(upright, modifier) {
        tools.forEach { ToolFor(it, viewModel, state, onOpen) }
        ToolButton(stringResource(R.string.done), {
            viewModel.done()
            onOpen(Choosing.Nothing)
        }, glyph = iconGlyph(VoltiIcons.Done))
    }
}

/** What the toolbar shows about the tools: which one I use, its colour, whether there is a mark to undo, what is open. */
internal data class ToolState(val tool: Tool, val color: PenColor, val canUndo: Boolean, val open: Choosing)

@Composable
private fun ToolFor(tool: ToolbarTool, viewModel: AnnotationViewModel, state: ToolState, onOpen: (Choosing) -> Unit) {
    val choosingColor = state.open == Choosing.Colour

    // A second tap goes back to the pen (or, when I hid it, to the first tool that I kept).
    fun toggle(it: Tool) {
        viewModel.pick(if (state.tool == it) viewModel.home else it)
        onOpen(Choosing.Nothing)
    }
    when (tool) {
        // The pen, and its colour. Its choices open beside the toolbar, as the symbols do, so there are few things
        // on the music at a time.
        ToolbarTool.PEN -> PenColourButton(state.color, choosingColor, picked = state.tool == Tool.Pen) {
            viewModel.pick(Tool.Pen)
            onOpen(if (choosingColor) Choosing.Nothing else Choosing.Colour)
        }

        ToolbarTool.HIGHLIGHTER -> ToolButton(
            stringResource(R.string.highlighter),
            selected = state.tool == Tool.Highlighter,
            onClick = { toggle(Tool.Highlighter) },
            glyph = iconGlyph(VoltiIcons.Highlighter),
        )

        ToolbarTool.TEXT -> ToolButton(
            stringResource(R.string.text),
            selected = state.tool == Tool.Text,
            onClick = { toggle(Tool.Text) },
            glyph = iconGlyph(VoltiIcons.Text),
        )

        ToolbarTool.SYMBOLS -> SymbolsButton(
            state.tool.takeIf { it is Tool.Stamp || it == Tool.Jump },
            viewModel.stamp,
            viewModel::pick,
            onOpen,
            { viewModel.home },
            state.open == Choosing.Symbol,
        )

        ToolbarTool.ERASER -> ToolButton(
            stringResource(R.string.eraser),
            selected = state.tool == Tool.Eraser,
            onClick = { toggle(Tool.Eraser) },
            glyph = iconGlyph(VoltiIcons.Eraser),
        )

        ToolbarTool.UNDO -> ToolButton(
            stringResource(R.string.undo),
            viewModel::undo,
            enabled = state.canUndo,
            glyph = iconGlyph(VoltiIcons.Undo),
        )
    }
}

/** A row at the bottom, a column at a side. On a second line (or column) where it does not fit, as on a phone. */
@Composable
private fun Flow(upright: Boolean, modifier: Modifier, buttons: @Composable () -> Unit) {
    if (upright) {
        FlowColumn(
            itemHorizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.s2, Alignment.CenterVertically),
            modifier = modifier.padding(horizontal = Space.s1, vertical = Space.s3),
        ) { buttons() }
    } else {
        FlowRow(
            itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s2, Alignment.CenterHorizontally),
            modifier = modifier.padding(horizontal = Space.s3, vertical = Space.s1),
        ) { buttons() }
    }
}

/** The colour of the pen as a swatch. A tap opens or closes the six colours to choose from. */
@Composable
private fun PenColourButton(color: PenColor, choosingColor: Boolean, picked: Boolean, onClick: () -> Unit) {
    val penColour = stringResource(R.string.pen_colour, stringResource(color.label))
    val colours = stringResource(if (choosingColor) R.string.colours_shown else R.string.colours_hidden)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(TouchTarget)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.choose_pen_colour), onClick = onClick)
            .semantics {
                contentDescription = penColour
                stateDescription = colours
            },
    ) { Swatch(color, picked = picked) }
}

/**
 * The symbols button. The first tap picks the [last] symbol (or the jump) again and opens the choice. The next tap goes
 * back to the pen, or to the [home] tool when I hid the pen. When Symbols is the home tool, a tap opens or closes the
 * choice. [stamp] is the symbol or the jump that I picked now, [choosing] whether the choice is open.
 */
@Composable
private fun SymbolsButton(
    stamp: Tool?,
    last: Tool,
    onPick: (Tool) -> Unit,
    onOpen: (Choosing) -> Unit,
    home: () -> Tool,
    choosing: Boolean,
) {
    ToolButton(
        stringResource(R.string.symbols),
        selected = stamp != null,
        // When I pick one, the button says which, and shows it.
        state = stamp?.let { stringResource(stampLabel(it)) },
        onClick = {
            when {
                stamp == null -> {
                    onPick(last)
                    onOpen(Choosing.Symbol)
                }

                // A second tap goes back to the pen, as the rubber does. For a different symbol, tap once more. The
                // choice opens at this one.
                home().button != ToolbarTool.SYMBOLS -> {
                    onPick(home())
                    onOpen(Choosing.Nothing)
                }

                else -> onOpen(if (choosing) Choosing.Nothing else Choosing.Symbol)
            }
        },
    ) { ink -> drawStamp(stamp ?: Tool.Stamp(Symbol.Fermata), center, size.minDimension * 0.5f, ink) }
}
