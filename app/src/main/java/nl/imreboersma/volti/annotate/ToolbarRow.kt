package nl.imreboersma.volti.annotate

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.components.iconGlyph

/** The six pen colours, out above the toolbar while I choose one. */
@Composable
internal fun ColourChooser(color: PenColor, onPick: (PenColor) -> Unit, modifier: Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(Space.s1),
        modifier = modifier.selectableGroup().horizontalScroll(rememberScrollState()).padding(Space.s2),
    ) {
        PenColor.entries.forEach { pen ->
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

/** The toolbar's own row: the pen's colour, symbols, rubber, zoom, whole page, undo, move and done. */
@Composable
internal fun Toolbar(
    viewModel: AnnotationViewModel,
    zoom: PageZoom,
    tool: Tool,
    color: PenColor,
    canUndo: Boolean,
    atTop: Boolean,
    open: Choosing,
    onOpen: (Choosing) -> Unit,
    onMove: () -> Unit,
    modifier: Modifier,
) {
    val stamp = tool as? Tool.Stamp
    val choosingColor = open == Choosing.Colour
    // Onto a second line where it doesn't fit, as on a phone.
    FlowRow(
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s2, Alignment.CenterHorizontally),
        modifier = modifier.padding(horizontal = Space.s3, vertical = Space.s1),
    ) {
        // The pen's colour; its six choices open above, as the symbols do: few things at a time on the music.
        PenColourButton(color, choosingColor, picked = tool !is Tool.Eraser) {
            onOpen(if (choosingColor) Choosing.Nothing else Choosing.Colour)
        }
        val hints = atTop // Hints below a toolbar at the top, above one at the bottom.
        SymbolsButton(stamp, choosing = open == Choosing.Symbol, hints, viewModel::pick, onOpen)
        ToolButton(
            stringResource(R.string.eraser),
            hints,
            selected = tool == Tool.Eraser,
            // Again: back to the pen, as the symbols button does.
            onClick = {
                viewModel.pick(if (tool == Tool.Eraser) Tool.Pen else Tool.Eraser)
                onOpen(Choosing.Nothing)
            },
            glyph = iconGlyph(VoltiIcons.Eraser),
        )
        // What two fingers do, for who can't use them: TalkBack, a keyboard, a switch (android.md).
        ToolButton(
            stringResource(R.string.zoom_in),
            hints,
            zoom::zoomIn,
            enabled = zoom.allowed && zoom.scale < MAX_ZOOM,
            glyph = iconGlyph(VoltiIcons.ZoomIn),
        )
        ToolButton(
            stringResource(R.string.whole_page),
            hints,
            zoom::reset,
            enabled = zoom.zoomed,
            glyph = iconGlyph(VoltiIcons.WholePage),
        )
        ToolButton(
            stringResource(R.string.undo),
            hints,
            viewModel::undo,
            enabled = canUndo,
            glyph = iconGlyph(VoltiIcons.Undo),
        )
        ToolButton(
            stringResource(if (atTop) R.string.move_down else R.string.move_up),
            hints,
            onMove,
            glyph = iconGlyph(if (atTop) VoltiIcons.MoveDown else VoltiIcons.MoveUp),
        )
        ToolButton(stringResource(R.string.done), hints, {
            viewModel.done()
            onOpen(Choosing.Nothing)
        }, glyph = iconGlyph(VoltiIcons.Done))
    }
}

/** The pen's colour as a swatch; a tap opens or closes the six to choose from. */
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

/** The symbols button: the first tap picks a symbol and opens the choice, a tap while choosing goes back to the pen. */
@Composable
private fun SymbolsButton(
    stamp: Tool.Stamp?,
    choosing: Boolean,
    hints: Boolean,
    onPick: (Tool) -> Unit,
    onOpen: (Choosing) -> Unit,
) {
    ToolButton(
        stringResource(R.string.symbols),
        hints,
        selected = stamp != null,
        // Once one is picked, it says which, and shows it.
        state = stamp?.let { stringResource(it.symbol.label) },
        onClick = {
            when {
                stamp == null -> {
                    onPick(Tool.Stamp(Symbol.Breath))
                    onOpen(Choosing.Symbol)
                }

                choosing -> {
                    onPick(Tool.Pen)
                    onOpen(Choosing.Nothing)
                }

                else -> onOpen(Choosing.Symbol) // Change the symbol.
            }
        },
    ) { ink -> drawSymbol(stamp?.symbol ?: Symbol.Fermata, center, size.minDimension * 0.5f, ink) }
}
