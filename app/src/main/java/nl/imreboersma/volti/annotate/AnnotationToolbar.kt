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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
import androidx.compose.ui.platform.LocalLayoutDirection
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
import androidx.compose.ui.unit.LayoutDirection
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
import nl.imreboersma.volti.data.ToolbarPlace
import nl.imreboersma.volti.data.shownItems
import nl.imreboersma.volti.ui.CornerButton
import nl.imreboersma.volti.ui.PageOverlay
import nl.imreboersma.volti.ui.Region
import nl.imreboersma.volti.ui.components.ComponentPreviews
import nl.imreboersma.volti.ui.components.PreviewSurface
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.components.iconGlyph
import nl.imreboersma.volti.ui.device
import nl.imreboersma.volti.ui.markProblemText
import nl.imreboersma.volti.ui.theme.LocalReaderColors
import nl.imreboersma.volti.ui.theme.ReaderColors
import androidx.compose.ui.graphics.drawscope.Stroke as Outline

/**
 * The reader's annotation controls: a corner button to start, then a toolbar with the pen's colours, the rubber,
 * undo and done. While the toolbar shows, a finger draws and two fingers zoom.
 */
@Composable
fun BoxScope.AnnotationControls(
    viewModel: AnnotationViewModel,
    onTurn: (Int) -> Unit,
    onOpenPrevious: (uri: String) -> Unit,
    canStart: Boolean = true,
) {
    val annotating by viewModel.annotating.collectAsStateWithLifecycle()
    val change by viewModel.change.collectAsStateWithLifecycle()
    val notSaved by MarkWrites.problem.collectAsStateWithLifecycle()
    val notice = viewModel.notice
    if (!annotating) TopNotices(change, notSaved, onOpenPrevious, notice::marksChecked, notice::later)
    if (!annotating) {
        // Nothing to annotate on the previous version. It is there to look at, and Back goes to the new one.
        if (canStart && change != ScoreChange.ShowingPrevious) {
            AnnotateButton(
                viewModel::start,
                Modifier.align(Alignment.TopEnd),
            )
        }
        return
    }
    val tool by viewModel.tool.collectAsStateWithLifecycle()
    val color by viewModel.color.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val settings by viewModel.toolbar.collectAsStateWithLifecycle()
    val marks by viewModel.marks.collectAsStateWithLifecycle()
    // A row of choices shows only while I choose, and only one at a time. More would cover more music than necessary.
    var open by rememberSaveable { mutableStateOf(Choosing.Nothing) }
    val choosing = open == Choosing.Symbol
    val choosingColor = open == Choosing.Color
    // Back (and Esc) does what Done does. It ends the annotation and does not leave the score. Only while the reader
    // is the resumed screen. A second Back during the crossfade away from it must still reach the screen before.
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    BackHandler(enabled = resumed) {
        viewModel.done()
        open = Choosing.Nothing
    }
    val panel = Modifier.panel(LocalReaderColors.current, RoundedCornerShape(24.dp))
    // The message about marks that Volti does not keep, and the choices, show where I make the marks. They move with
    // the toolbar: above it at the bottom, beside it at a side.
    val choices: @Composable () -> Unit = {
        notSaved?.let { MarksNotSaved(it, panel.padding(horizontal = Space.s4, vertical = Space.s2)) }
        StampChoices(viewModel, tool, color, choosing, onTurn, onClose = { open = Choosing.Nothing }, panel)
        if (choosingColor) {
            // A colour applies to the symbols too. The next symbol that I stamp takes it.
            ColorChooser(color, marks.colors.shownItems(), onPick = { pen ->
                viewModel.pickColor(pen)
                open = Choosing.Nothing
            }, modifier = panel)
        }
    }
    val toolbar: @Composable () -> Unit = {
        Toolbar(
            viewModel,
            settings?.toolbarTools.orEmpty().shownItems(),
            ToolState(tool, color, canUndo, open),
            onOpen = { open = it },
            panel,
            upright = settings?.toolbarPlace != ToolbarPlace.BOTTOM,
        )
    }
    // Nothing until Settings is read, so that the toolbar does not jump from the bottom to a side.
    settings?.let { Placed(it.toolbarPlace, choices, toolbar) }
}

/**
 * The side of a toolbar at the left or the right, where its long-press hint shows. At the bottom the hint shows above
 * the toolbar.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal val LocalHintSide = staticCompositionLocalOf { TooltipAnchorPosition.Above }

/** The toolbar at the edge that I chose in Settings, with the choices and messages on its side towards the music. */
@OptIn(ExperimentalMaterial3Api::class) // The side of the long-press hint.
@Composable
private fun BoxScope.Placed(place: ToolbarPlace, choices: @Composable () -> Unit, toolbar: @Composable () -> Unit) {
    // Clear of the camera cutout and the system's gesture edges, also with the bars hidden on stage.
    val edge = Modifier.windowInsetsPadding(WindowInsets.safeContent).padding(Space.s3)
    if (place == ToolbarPlace.BOTTOM) {
        // At the bottom, because the top has the back and annotate buttons, and on phones the camera. I reach the
        // last staff when I zoom in with two fingers.
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.s2),
            modifier = Modifier.align(Alignment.BottomCenter).then(edge),
        ) {
            choices()
            toolbar()
        }
        return
    }
    // The left and the right of the screen, also in a language that reads from right to left. When I turn the
    // tablet, the toolbar stays at the same side.
    val left = place == ToolbarPlace.LEFT
    val direction = LocalLayoutDirection.current
    // The choices come first, as at the bottom, so TalkBack and Tab find them before the toolbar. A row from right
    // to left puts the first item at the right.
    CompositionLocalProvider(LocalLayoutDirection provides if (left) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s2),
            modifier = Modifier
                .align(if (left) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
                .then(edge)
                // Below Back, which is at the top left.
                .then(if (left) Modifier.padding(top = TouchTarget + Space.s3) else Modifier),
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Column(
                    horizontalAlignment = if (left) AbsoluteAlignment.Left else AbsoluteAlignment.Right,
                    verticalArrangement = Arrangement.spacedBy(Space.s2),
                    modifier = Modifier.weight(1f, fill = false),
                ) { choices() }
                CompositionLocalProvider(
                    LocalHintSide provides if (left) TooltipAnchorPosition.Right else TooltipAnchorPosition.Left,
                    content = toolbar,
                )
            }
        }
    }
}

/** The corner button that starts the annotation. */
@Composable
private fun AnnotateButton(onClick: () -> Unit, modifier: Modifier) {
    CornerButton(
        stringResource(R.string.annotate),
        onClick,
        modifier,
        glyph = iconGlyph(VoltiIcons.Annotate),
    )
}

/** On the reader's surround with a ring, over the music. */
private fun Modifier.framed(colors: ReaderColors, shape: Shape) =
    clip(shape).background(colors.surround).border(1.5.dp, colors.message, shape)

/** One of the toolbar's panels, on the reader's surround with a ring. */
private fun Modifier.panel(colors: ReaderColors, shape: Shape): Modifier {
    // A touch in a gap between the buttons of a panel must not reach the page. Any touch handling keeps it from the
    // page below. When the panel takes the release that no button took, the touch is not a page turn. Down and move
    // belong to the buttons, because the panel would cancel their clicks if it took them.
    return framed(colors, shape)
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
}

/** Below the top buttons, when I do not annotate: the change of the score, and marks that Volti does not keep. */
@Composable
private fun BoxScope.TopNotices(
    change: ScoreChange?,
    notSaved: MarkProblem?,
    onOpenPrevious: (String) -> Unit,
    onChecked: () -> Unit,
    onLater: () -> Unit,
) {
    // Below the top buttons, because the bottom is for the setlist line. The pen writes without Annotate, so the
    // message about marks that Volti does not keep is here too. Only the notice takes taps: it never stops a page turn.
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.s2),
        modifier = Modifier
            .align(Alignment.TopCenter)
            .windowInsetsPadding(WindowInsets.safeContent)
            .padding(top = BELOW_CORNER_BUTTONS, start = Space.s3, end = Space.s3),
    ) {
        change?.let { ChangeNotice(it, onOpenPrevious, onChecked, onLater) }
        notSaved?.let {
            MarksNotSaved(
                it,
                Modifier.framed(
                    LocalReaderColors.current,
                    RoundedCornerShape(24.dp),
                ).padding(horizontal = Space.s4, vertical = Space.s2),
            )
        }
    }
}

/**
 * The score changed under my marks. Say so below the top buttons, with the version before, to compare. I check it.
 * Volti does not move marks to where it thinks they belong. On that previous version itself, say which version it is.
 */
@Composable
private fun ChangeNotice(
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
            .framed(colors, shape)
            // A tap on the text is not a page turn (as on the toolbar, this takes the release that nobody took).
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
                // Wraps at a large font size or on a phone, so that Not now, the way out, always stays on screen.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s2, Alignment.CenterHorizontally)) {
                    // Not after a restore: the previous version's PDF is not on this device.
                    change.previousUri?.let { uri ->
                        TextButton(
                            onClick = { onOpenPrevious(uri) },
                        ) { Text(stringResource(R.string.previous_version), color = colors.message) }
                    }
                    TextButton(
                        onClick = onChecked,
                    ) { Text(stringResource(R.string.marks_checked), color = colors.message) }
                    // Not now, during a rehearsal. Hidden until the part opens again. Volti keeps the previous version.
                    TextButton(onClick = onLater) { Text(stringResource(R.string.not_now), color = colors.message) }
                }
            }

            ScoreChange.ShowingPrevious ->
                Text(stringResource(R.string.previous_version_text), color = colors.message)
        }
    }
}

/**
 * The symbols (and the jump) to pick from while [choosing]. Otherwise, with a jump half set, how to set its target.
 * Each one is a panel. [modifier] draws it.
 */
@Composable
private fun StampChoices(
    viewModel: AnnotationViewModel,
    tool: Tool,
    color: PenColor,
    choosing: Boolean,
    onTurn: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val jumpStart by viewModel.jumpStart.collectAsStateWithLifecycle()
    val marks by viewModel.marks.collectAsStateWithLifecycle()
    when {
        choosing && (tool is Tool.Stamp || tool == Tool.Jump) -> StampChooser(
            tool,
            marks.stamps.shownItems(),
            Color(color.argb),
            onPick = {
                viewModel.pick(it)
                onClose()
            },
            modifier = modifier,
        )

        jumpStart != null ->
            JumpTarget(onTurn, viewModel::cancelJump, modifier.padding(horizontal = Space.s4, vertical = Space.s2))
    }
}

/**
 * A jump that I placed, which waits for its target. The panel says so, with a turn in each direction past every jump,
 * to the page that it goes to. [onTurn]: +1 or -1.
 */
@Composable
private fun JumpTarget(onTurn: (Int) -> Unit, onCancel: () -> Unit, modifier: Modifier) {
    val colors = LocalReaderColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(stringResource(R.string.jump_where_to), color = colors.message)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s2, Alignment.CenterHorizontally)) {
            TextButton(
                onClick = { onTurn(-1) },
            ) { Text(stringResource(R.string.previous_page), color = colors.message) }
            TextButton(onClick = { onTurn(+1) }) { Text(stringResource(R.string.next_page), color = colors.message) }
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel), color = colors.message) }
        }
    }
}

/** What a stamp tool is called: its symbol, or Jump. */
internal fun stampLabel(tool: Tool) = (tool as? Tool.Stamp)?.symbol?.label ?: R.string.jump

/** A stamp tool's glyph: its symbol, or a jump's arrow. */
internal fun DrawScope.drawStamp(tool: Tool, center: Offset, size: Float, ink: Color) {
    if (tool is Tool.Stamp) drawSymbol(tool.symbol, center, size, ink) else drawJumpEnd(true, null, center, size, ink)
}

/**
 * The [stamps] that I keep (symbols and the jump), on paper: a black one shows on a dark surround too. One scroll row:
 * low.
 */
@Composable
private fun StampChooser(
    picked: Tool,
    stamps: List<Tool>,
    ink: Color,
    onPick: (Tool) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalReaderColors.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(Space.s1),
        modifier = modifier.horizontalScroll(rememberScrollState()).padding(Space.s2),
    ) {
        stamps.forEach { symbol ->
            val isPicked = picked == symbol
            val label = stringResource(stampLabel(symbol))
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
            ) { drawStamp(symbol, center, size.minDimension * 0.55f, ink) }
        }
    }
}

/** Volti cannot save marks. What I draw now is gone when the part closes. This stays until Volti saves a mark again. */
@Composable
private fun MarksNotSaved(problem: MarkProblem, modifier: Modifier) {
    Text(
        markProblemText(LocalResources.current, problem, device()),
        color = LocalReaderColors.current.message,
        modifier = modifier,
    )
}

/**
 * A toolbar button as a drawn icon. I find it at a glance during a rehearsal, but I must read a word. The word is its
 * label for TalkBack, and shows beside the toolbar on a long press. [selected]: a tool that stays on
 * (symbols, rubber) has a thick ring, as a picked colour does. Null for a button that only acts. No icon library.
 */
@OptIn(ExperimentalMaterial3Api::class) // The long-press hint.
@Composable
internal fun ToolButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    selected: Boolean? = null,
    state: String? = null,
    glyph: DrawScope.(ink: Color) -> Unit,
) {
    val message = LocalReaderColors.current.message
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            LocalHintSide.current,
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

/** Which row of choices shows beside the toolbar: at most one. */
internal enum class Choosing { Nothing, Symbol, Color }

/** A colour as a 36 dp circle in its 48 dp target; the picked one with a thick ring. */
@Composable
internal fun Swatch(pen: PenColor, picked: Boolean) {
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

/** The toolbar's buttons and the pen colours, on the reader's surround, as over a page. */
@ComponentPreviews
@Composable
internal fun ToolbarPreview() = PreviewSurface {
    Column(modifier = Modifier.background(LocalReaderColors.current.surround).padding(Space.s2)) {
        // Onto a second line where it does not fit, as the toolbar does on a phone.
        FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(TouchTarget),
            ) { Swatch(PenColor.Black, picked = true) }
            ToolButton("Highlighter", {}, selected = false, glyph = iconGlyph(VoltiIcons.Highlighter))
            ToolButton("Text", {}, selected = false, glyph = iconGlyph(VoltiIcons.Text))
            ToolButton(
                "Symbols",
                {},
                selected = true,
            ) { ink -> drawSymbol(Symbol.Fermata, center, size.minDimension * 0.5f, ink) }
            ToolButton("Eraser", {}, selected = false, glyph = iconGlyph(VoltiIcons.Eraser))
            ToolButton("Undo", {}, glyph = iconGlyph(VoltiIcons.Undo))
            ToolButton("Done", {}, glyph = iconGlyph(VoltiIcons.Done))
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
        StampChooser(Tool.Stamp(Symbol.Fermata), STAMP_TOOLS, Color(PenColor.Black.argb), onPick = {}, modifier = panel)
        JumpTarget(onTurn = {}, onCancel = {}, panel.padding(horizontal = Space.s4, vertical = Space.s2))
    }
}
