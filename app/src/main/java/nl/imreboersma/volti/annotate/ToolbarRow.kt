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
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.components.iconGlyph

/** The six pen colours, open beside the toolbar when I choose one. */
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

/**
 * The toolbar itself: the pen and its colour, highlighter, text, symbols, rubber, undo and done. A row at the bottom,
 * a column at a side ([upright]).
 */
@Composable
internal fun Toolbar(
    viewModel: AnnotationViewModel,
    tool: Tool,
    color: PenColor,
    canUndo: Boolean,
    open: Choosing,
    onOpen: (Choosing) -> Unit,
    modifier: Modifier,
    upright: Boolean = false,
) {
    val stamp = tool.takeIf { it is Tool.Stamp || it == Tool.Jump }
    val choosingColor = open == Choosing.Colour
    val buttons: @Composable () -> Unit = {
        // The pen, and its colour. Its six choices open beside the toolbar, as the symbols do, so there are few things on the music
        // at a time. From a symbol or the rubber, back to the pen.
        PenColourButton(color, choosingColor, picked = tool == Tool.Pen) {
            viewModel.pick(Tool.Pen)
            onOpen(if (choosingColor) Choosing.Nothing else Choosing.Colour)
        }
        ToolButton(
            stringResource(R.string.highlighter),
            selected = tool == Tool.Highlighter,
            // A second tap goes back to the pen, as the rubber does.
            onClick = {
                viewModel.pick(if (tool == Tool.Highlighter) Tool.Pen else Tool.Highlighter)
                onOpen(Choosing.Nothing)
            },
            glyph = iconGlyph(VoltiIcons.Highlighter),
        )
        ToolButton(
            stringResource(R.string.text),
            selected = tool == Tool.Text,
            onClick = {
                viewModel.pick(if (tool == Tool.Text) Tool.Pen else Tool.Text)
                onOpen(Choosing.Nothing)
            },
            glyph = iconGlyph(VoltiIcons.Text),
        )
        SymbolsButton(stamp, viewModel.lastStamp, viewModel::pick, onOpen)
        ToolButton(
            stringResource(R.string.eraser),
            selected = tool == Tool.Eraser,
            // A second tap goes back to the pen, as the symbols button does.
            onClick = {
                viewModel.pick(if (tool == Tool.Eraser) Tool.Pen else Tool.Eraser)
                onOpen(Choosing.Nothing)
            },
            glyph = iconGlyph(VoltiIcons.Eraser),
        )
        ToolButton(
            stringResource(R.string.undo),
            viewModel::undo,
            enabled = canUndo,
            glyph = iconGlyph(VoltiIcons.Undo),
        )
        ToolButton(stringResource(R.string.done), {
            viewModel.done()
            onOpen(Choosing.Nothing)
        }, glyph = iconGlyph(VoltiIcons.Done))
    }
    Flow(upright, modifier, buttons)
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
 * back to the pen. [stamp] is the symbol or the jump that I picked now.
 */
@Composable
private fun SymbolsButton(stamp: Tool?, last: Tool, onPick: (Tool) -> Unit, onOpen: (Choosing) -> Unit) {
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
                else -> {
                    onPick(Tool.Pen)
                    onOpen(Choosing.Nothing)
                }
            }
        },
    ) { ink -> drawStamp(stamp ?: Tool.Stamp(Symbol.Fermata), center, size.minDimension * 0.5f, ink) }
}
