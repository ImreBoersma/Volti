package nl.imreboersma.volti.annotate

import android.graphics.Matrix
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.withMatrix
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.InputToolType
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import nl.imreboersma.volti.R
import nl.imreboersma.volti.ui.CornerButton
import nl.imreboersma.volti.ui.PageOverlay
import nl.imreboersma.volti.ui.Region
import nl.imreboersma.volti.ui.components.ComponentPreviews
import nl.imreboersma.volti.ui.components.PreviewSurface
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.device
import nl.imreboersma.volti.ui.markProblemText
import nl.imreboersma.volti.ui.theme.LocalReaderColors
import androidx.compose.ui.graphics.drawscope.Stroke as Outline

/**
 * The reader's annotation controls: a corner button to start, then a toolbar with the pen's colours, the rubber,
 * zoom, undo and done. While the toolbar is out, a finger draws. [zoom]: the one two fingers change too.
 */
@Composable
fun BoxScope.AnnotationControls(viewModel: AnnotationViewModel, zoom: PageZoom, onOpenPrevious: (uri: String) -> Unit) {
    val annotating by viewModel.annotating.collectAsStateWithLifecycle()
    val change by viewModel.change.collectAsStateWithLifecycle()
    val notSaved by MarkWrites.problem.collectAsStateWithLifecycle()
    if (!annotating) change?.let { ChangeNotice(it, onOpenPrevious, viewModel::marksChecked, viewModel::later) }
    // On the previous version, nothing to annotate: it is there to look at.
    if (!annotating && change != ScoreChange.ShowingPrevious) {
        CornerButton(
            stringResource(R.string.annotate),
            stringResource(R.string.show_annotate_button),
            viewModel::start,
            Modifier.align(Alignment.TopEnd),
        ) { ink ->
            // A pencil, at an angle.
            val s = 2.5.dp.toPx()
            val c = size.width / 2
            val d = 9.dp.toPx()
            drawLine(ink, Offset(c - d, c + d), Offset(c + d, c - d), s * 2, StrokeCap.Round)
            drawLine(ink, Offset(c - d - 3.dp.toPx(), c + d + 3.dp.toPx()), Offset(c - d, c + d), s, StrokeCap.Round)
        }
        return
    }
    val colors = LocalReaderColors.current
    val tool by viewModel.tool.collectAsStateWithLifecycle()
    val color by viewModel.color.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    // At the bottom: the top has the back and annotate buttons, and on phones the camera. Moved to the top (below
    // those) to reach the last staff.
    var atTop by rememberSaveable { mutableStateOf(false) }
    // A row of choices is out only while choosing, and one at a time: it would cover more music than it needs to.
    var open by rememberSaveable { mutableStateOf(Choosing.Nothing) }
    val choosing = open == Choosing.Symbol
    val choosingColor = open == Choosing.Colour
    // Back (and Esc) does what Done does: it leaves annotating, not the score. Only while the reader is the resumed
    // screen: a second Back during the crossfade out of it must still reach the screen before.
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    BackHandler(enabled = resumed) {
        viewModel.done()
        open = Choosing.Nothing
    }
    val shape = RoundedCornerShape(24.dp)

    // A touch in a gap between a panel's buttons must not reach the page: having touch handling at all keeps it from
    // the page underneath, and taking the release that no button took keeps it from being a page turn. Down and move
    // are the buttons' own: taking those would cancel their clicks.
    fun Modifier.panel() = clip(shape)
        .background(colors.surround)
        .border(1.5.dp, colors.message, shape)
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent().changes.forEach {
                        if (it.previousPressed && !it.pressed &&
                            !it.isConsumed
                        ) {
                            it.consume()
                        }
                    }
                }
            }
        }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.s2),
        modifier = Modifier
            .align(if (atTop) Alignment.TopCenter else Alignment.BottomCenter)
            // Clear of the camera cutout and the system's gesture edges, also with the bars hidden on stage.
            .windowInsetsPadding(WindowInsets.safeContent)
            .padding(horizontal = Space.s3)
            .padding(top = if (atTop) BELOW_CORNER_BUTTONS else 0.dp, bottom = if (atTop) 0.dp else Space.s3),
    ) {
        // Marks that aren't kept, said where they are made: it moves with the toolbar, up or down.
        notSaved?.let { MarksNotSaved(it, Modifier.panel().padding(horizontal = Space.s4, vertical = Space.s2)) }
        val stamp = tool as? Tool.Stamp
        if (stamp != null && choosing) {
            StampChooser(stamp.symbol, Color(color.argb), onPick = {
                viewModel.pick(Tool.Stamp(it))
                open = Choosing.Nothing
            }, modifier = Modifier.panel())
        }
        if (choosingColor) {
            // A colour goes for the symbols too; picked while stamping, it stays with the symbol.
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.s1),
                modifier = Modifier.panel().selectableGroup().horizontalScroll(rememberScrollState()).padding(Space.s2),
            ) {
                PenColor.entries.forEach { pen ->
                    val picked = color == pen
                    val label = stringResource(pen.label)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(TouchTarget)
                            .clip(CircleShape)
                            .clickable(role = Role.RadioButton) {
                                viewModel.pickColor(pen)
                                open = Choosing.Nothing
                            }
                            .semantics {
                                contentDescription = label
                                selected = picked
                            },
                    ) { Swatch(pen, picked) }
                }
            }
        }
        // Onto a second line where it doesn't fit, as on a phone.
        FlowRow(
            itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s2, Alignment.CenterHorizontally),
            modifier = Modifier.panel().padding(horizontal = Space.s3, vertical = Space.s1),
        ) {
            // The pen's colour; its six choices open above, as the symbols do: few things at a time on the music.
            val penColour = stringResource(R.string.pen_colour, stringResource(color.label))
            val colours = stringResource(if (choosingColor) R.string.colours_shown else R.string.colours_hidden)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(TouchTarget)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.choose_pen_colour)) {
                        open = if (choosingColor) Choosing.Nothing else Choosing.Colour
                    }
                    .semantics {
                        contentDescription = penColour
                        stateDescription = colours
                    },
            ) { Swatch(color, picked = tool !is Tool.Eraser) }
            val hints = atTop // Hints below a toolbar at the top, above one at the bottom.
            ToolButton(
                stringResource(R.string.symbols),
                hints,
                selected = stamp != null,
                // Once one is picked, it says which, and shows it.
                state = stamp?.let { stringResource(it.symbol.label) },
                onClick = {
                    when {
                        stamp == null -> {
                            viewModel.pick(Tool.Stamp(Symbol.Breath))
                            open = Choosing.Symbol
                        }

                        choosing -> {
                            viewModel.pick(Tool.Pen)
                            open = Choosing.Nothing
                        }

                        else -> open = Choosing.Symbol // Change the symbol.
                    }
                },
            ) { ink -> drawSymbol(stamp?.symbol ?: Symbol.Fermata, center, size.minDimension * 0.5f, ink) }
            ToolButton(
                stringResource(R.string.eraser),
                hints,
                selected = tool == Tool.Eraser,
                // Again: back to the pen, as the symbols button does.
                onClick = {
                    viewModel.pick(if (tool == Tool.Eraser) Tool.Pen else Tool.Eraser)
                    open = Choosing.Nothing
                },
                glyph = DrawScope::eraserGlyph,
            )
            // What two fingers do, for who can't use them: TalkBack, a keyboard, a switch (android.md).
            ToolButton(
                stringResource(R.string.zoom_in),
                hints,
                zoom::zoomIn,
                enabled = zoom.allowed && zoom.scale < MAX_ZOOM,
                glyph = DrawScope::zoomInGlyph,
            )
            ToolButton(
                stringResource(R.string.whole_page),
                hints,
                zoom::reset,
                enabled = zoom.zoomed,
                glyph = DrawScope::wholePageGlyph,
            )
            ToolButton(
                stringResource(R.string.undo),
                hints,
                viewModel::undo,
                enabled = canUndo,
                glyph = DrawScope::undoGlyph,
            )
            ToolButton(
                stringResource(if (atTop) R.string.move_down else R.string.move_up),
                hints,
                { atTop = !atTop },
            ) { ink -> moveGlyph(ink, down = atTop) }
            ToolButton(stringResource(R.string.done), hints, {
                viewModel.done()
                open = Choosing.Nothing
            }, glyph = DrawScope::doneGlyph)
        }
    }
}

/**
 * The score changed under my marks: say so, below the top buttons, with the version before to compare against. I
 * check; Volti doesn't move marks to where it thinks they belong. On that previous version itself, say which it is.
 */
@Composable
private fun BoxScope.ChangeNotice(
    change: ScoreChange,
    onOpenPrevious: (String) -> Unit,
    onChecked: () -> Unit,
    onLater: () -> Unit,
) {
    val colors = LocalReaderColors.current
    val shape = RoundedCornerShape(24.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .windowInsetsPadding(WindowInsets.safeContent)
            .padding(top = BELOW_CORNER_BUTTONS, start = Space.s3, end = Space.s3)
            .clip(shape)
            .background(colors.surround)
            .border(1.5.dp, colors.message, shape)
            // A tap on the text is no page turn (as on the toolbar: the release nobody took is taken here).
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach {
                            if (it.previousPressed && !it.pressed &&
                                !it.isConsumed
                            ) {
                                it.consume()
                            }
                        }
                    }
                }
            }
            .padding(horizontal = Space.s4, vertical = Space.s2),
    ) {
        when (change) {
            is ScoreChange.Changed -> {
                Text(stringResource(R.string.part_changed), color = colors.message)
                // Wraps at a large font size or on a phone: Not now, the way out, is never pushed off.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s2, Alignment.CenterHorizontally)) {
                    TextButton(
                        onClick = { onOpenPrevious(change.previousUri) },
                    ) { Text(stringResource(R.string.previous_version), color = colors.message) }
                    TextButton(
                        onClick = onChecked,
                    ) { Text(stringResource(R.string.marks_checked), color = colors.message) }
                    // Not now, mid-rehearsal: hidden for this opening, the previous version kept.
                    TextButton(onClick = onLater) { Text(stringResource(R.string.not_now), color = colors.message) }
                }
            }

            ScoreChange.ShowingPrevious ->
                Text(stringResource(R.string.previous_version_text), color = colors.message)
        }
    }
}

/** The symbols to stamp, on paper, so a black one shows on a dark surround too. One row, scrolling: low. */
@Composable
private fun StampChooser(picked: Symbol, ink: Color, onPick: (Symbol) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalReaderColors.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(Space.s1),
        modifier = modifier.horizontalScroll(rememberScrollState()).padding(Space.s2),
    ) {
        Symbol.entries.forEach { symbol ->
            val isPicked = picked == symbol
            val label = stringResource(symbol.label)
            Canvas(
                modifier = Modifier
                    .size(TouchTarget)
                    .clip(CircleShape)
                    .background(colors.markPaper)
                    .border(if (isPicked) 3.dp else 1.dp, colors.message, CircleShape)
                    .clickable(role = Role.RadioButton) { onPick(symbol) }
                    .semantics {
                        contentDescription = label
                        selected = isPicked
                    },
            ) { drawSymbol(symbol, center, size.minDimension * 0.55f, ink) }
        }
    }
}

/** Marks can't be saved: what is drawn now is gone when the part closes. Until a mark is saved again. */
@Composable
private fun MarksNotSaved(problem: MarkProblem, modifier: Modifier) {
    Text(
        markProblemText(LocalResources.current, problem, device()),
        color = LocalReaderColors.current.message,
        modifier = modifier,
    )
}

/**
 * A toolbar button as a drawn icon: found at a glance mid-rehearsal, where a word has to be read. The word is its
 * label for TalkBack and shows on a long press, below the toolbar if [hints] (it is at the top), else above. [selected]: a tool that stays on
 * (symbols, rubber) has a thick ring, as a picked colour does; null for a button that only acts. Drawn: no icon library.
 */
@OptIn(ExperimentalMaterial3Api::class) // The long-press hint.
@Composable
private fun ToolButton(
    label: String,
    hints: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
    selected: Boolean? = null,
    state: String? = null,
    glyph: DrawScope.(ink: Color) -> Unit,
) {
    val message = LocalReaderColors.current.message
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            if (hints) TooltipAnchorPosition.Below else TooltipAnchorPosition.Above,
        ),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        Canvas(
            modifier = Modifier
                .size(TouchTarget)
                .clip(CircleShape)
                .then(
                    if (selected == null) {
                        Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                    } else {
                        Modifier.selectable(selected, enabled = enabled, role = Role.Button, onClick = onClick)
                    },
                )
                .semantics {
                    contentDescription = label
                    state?.let { stateDescription = it }
                },
        ) {
            val ink = if (enabled) message else message.copy(alpha = 0.38f)
            if (selected == true) {
                drawCircle(
                    ink,
                    radius = size.minDimension / 2 - 1.5.dp.toPx(),
                    style = Outline(3.dp.toPx()),
                )
            }
            glyph(ink)
        }
    }
}

/** Clear of the corner buttons above: their padding, their target and the padding again. */
private val BELOW_CORNER_BUTTONS = Space.s3 + TouchTarget + Space.s3

/** Between a swatch's ring and its colour: a 24 dp dot in the 36 dp circle. */
private val SWATCH_RING = 6.dp

/** Which row of choices is out above the toolbar: at most one. */
private enum class Choosing { Nothing, Symbol, Colour }

/** A colour as a 36 dp circle in its 48 dp target; the picked one with a thick ring. */
@Composable
private fun Swatch(pen: PenColor, picked: Boolean) {
    val ring = LocalReaderColors.current.message
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            // On paper, as the symbols are: black and purple show on a dark reader too.
            .background(LocalReaderColors.current.markPaper)
            .border(if (picked) 3.dp else 1.dp, ring, CircleShape)
            .padding(SWATCH_RING)
            .clip(CircleShape)
            .background(Color(pen.argb)),
    )
}

/** The toolbar's buttons and the six pen colours, on the reader's surround, as over a page. */
@ComponentPreviews
@Composable
internal fun ToolbarPreview() = PreviewSurface {
    Column(modifier = Modifier.background(LocalReaderColors.current.surround).padding(Space.s2)) {
        // Onto a second line where it doesn't fit, as the toolbar does on a phone.
        FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(TouchTarget),
            ) { Swatch(PenColor.Black, picked = true) }
            ToolButton(
                "Symbols",
                false,
                {},
                selected = true,
            ) { ink -> drawSymbol(Symbol.Fermata, center, size.minDimension * 0.5f, ink) }
            ToolButton("Eraser", false, {}, selected = false, glyph = DrawScope::eraserGlyph)
            ToolButton("Zoom in", false, {}, glyph = DrawScope::zoomInGlyph)
            ToolButton("Whole page", false, {}, enabled = false, glyph = DrawScope::wholePageGlyph)
            ToolButton("Undo", false, {}, glyph = DrawScope::undoGlyph)
            ToolButton("Move up", false, {}) { ink -> moveGlyph(ink, down = false) }
            ToolButton("Done", false, {}, glyph = DrawScope::doneGlyph)
        }
        Row {
            PenColor.entries.forEach { pen ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(TouchTarget),
                ) { Swatch(pen, picked = pen == PenColor.Red) }
            }
        }
    }
}

@ComponentPreviews
@Composable
internal fun ReaderMessagesPreview() = PreviewSurface {
    val colors = LocalReaderColors.current
    val panel = RoundedCornerShape(
        24.dp,
    ).let { Modifier.clip(it).background(colors.surround).border(1.5.dp, colors.message, it) }
    Box(modifier = Modifier.background(colors.surround).fillMaxWidth()) {
        // As tall as the notice: none of it cut off.
        ChangeNotice(ScoreChange.Changed("file:///previous.pdf"), onOpenPrevious = {}, onChecked = {}, onLater = {})
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(Space.s2),
        modifier = Modifier.background(colors.surround).padding(Space.s2),
    ) {
        MarksNotSaved(MarkProblem.Full, panel.padding(horizontal = Space.s4, vertical = Space.s2))
        StampChooser(Symbol.Fermata, Color(PenColor.Black.argb), onPick = {}, modifier = panel)
    }
}
