package nl.imreboersma.volti.annotate

import android.graphics.BlendMode
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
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
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.withMatrix
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokeInputBatch
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.R
import nl.imreboersma.volti.ui.CornerButton
import nl.imreboersma.volti.ui.LocalInvert
import nl.imreboersma.volti.ui.PageOverlay
import nl.imreboersma.volti.ui.Region
import nl.imreboersma.volti.ui.components.ComponentPreviews
import nl.imreboersma.volti.ui.components.PreviewSurface
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.components.oneLine
import nl.imreboersma.volti.ui.device
import nl.imreboersma.volti.ui.invertedArgb
import nl.imreboersma.volti.ui.markProblemText
import nl.imreboersma.volti.ui.theme.LocalReaderColors
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.drawscope.Stroke as Outline

private fun PageGeometry.pageToScreen() = Matrix().apply { setValues(pageToScreenValues() + floatArrayOf(0f, 0f, 1f)) }

/**
 * The annotations of [pages], over the pages as the reader shows them: one page, or two side by side. A whole page also
 * takes input. A pen draws, and its rubber end or its held button erases. When I annotate, a finger also draws. The
 * reader gets all other touches and turns the page. In a half turn of one page, the annotations show but do not take
 * input.
 */
@Composable
fun PageAnnotations(pages: List<PageOverlay>, viewModel: AnnotationViewModel, zoom: PageZoom) {
    val strokes by viewModel.strokes.collectAsStateWithLifecycle()
    val symbols by viewModel.symbols.collectAsStateWithLifecycle()
    val jumps by viewModel.jumps.collectAsStateWithLifecycle()
    val jumpStart by viewModel.jumpStart.collectAsStateWithLifecycle()
    val color by viewModel.color.collectAsStateWithLifecycle()
    val annotating by viewModel.annotating.collectAsStateWithLifecycle()
    val editing by viewModel.editing.collectAsStateWithLifecycle()
    // The symbol (or end of a jump, or text) that I place or drag, and where it will land. It follows the pen.
    val stamping = remember { mutableStateOf<Stamping?>(null) }
    // The whole page again when annotation stops, and after a turn (also a half turn). A new page starts whole.
    LaunchedEffect(annotating) { if (!annotating) zoom.reset() }
    LaunchedEffect(pages.map { Triple(it.index, it.region, it.area) }) {
        zoom.reset()
        zoom.allow(whole = pages.all { it.region == Region.Whole })
    }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val geometries = remember(pages, box, zoom.scale, zoom.offset) { geometries(pages, box, zoom) }
    // With, for the trace of #5, how many strokes each page drew last.
    val (renderer, drawnCounts) = remember { CanvasStrokeRenderer.create() to mutableMapOf<Int, Int>() }
    val zoomedIn = stringResource(R.string.zoomed_in)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .semantics { if (zoom.zoomed) stateDescription = zoomedIn },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            for ((index, geometry) in geometries) {
                cutToItsLine(geometry) {
                    val toScreen = geometry.pageToScreen()
                    drawIntoCanvas { canvas ->
                        // The renderer draws in the canvas's own coordinates. The transform only tells it the
                        // resolution.
                        canvas.nativeCanvas.withMatrix(toScreen) {
                            drawStrokes(strokes[index].orEmpty(), renderer, toScreen)
                        }
                        drawnCounts.trace(index, strokes[index], annotating)
                    }
                    // Not the text that I type or drag now: it shows where I have it.
                    drawSymbols(
                        symbols[index].orEmpty(),
                        geometry,
                        setOfNotNull(editing?.was?.id, stamping.value?.mark?.id),
                    )
                    drawJumps(jumps, jumpStart?.takeIf { it.page == index }, index, geometry, color)
                }
            }
        }
        // Input only after the score's identity and its stored strokes are here. Volti would lose a stroke before then.
        val ready by viewModel.ready.collectAsStateWithLifecycle()
        val input = geometries.filterIndexed { i, _ -> pages[i].region == Region.Whole && !pages[i].onlyToSee }
        if (input.isNotEmpty() && ready) InkInput(input, pages.any { it.slot != null }, viewModel, stamping)
        editing?.let { edit ->
            val geometry = input.holding(edit.page, edit.at) ?: return@let
            TextEditor(edit, geometry, box, viewModel)
        }
    }
}

/**
 * The text that I type, where it goes on the page, at its size there. The keyboard opens with it. Done, or a tap
 * somewhere else, places it. So does a turn away from its page, or when I leave the reader. Inside [box], and above the
 * keyboard when the keyboard would cover it, so that I see what I type.
 */
@Composable
private fun TextEditor(edit: TextEdit, geometry: PageGeometry, box: IntSize, viewModel: AnnotationViewModel) {
    val density = LocalDensity.current
    val color by viewModel.color.collectAsStateWithLifecycle()
    val size = TEXT_SIZE * geometry.scale
    val start = edit.was?.text.orEmpty()
    var value by remember(edit) { mutableStateOf(TextFieldValue(start, TextRange(start.length))) }
    val focus = remember { FocusRequester() }
    val keyboard = WindowInsets.ime.getBottom(density)
    val at = geometry.toScreen(edit.at)
    val minWidth = size * 2
    val left = at.x.coerceIn(0f, (box.width - minWidth).coerceAtLeast(0f))
    val top = (at.y - size * FIELD_HEIGHT / 2).coerceAtMost(
        box.height - keyboard - size * FIELD_HEIGHT,
    ).coerceAtLeast(0f)
    val label = stringResource(R.string.text)
    BasicTextField(
        value = value,
        onValueChange = {
            value = it.copy(text = it.text.oneLine())
            viewModel.texts.type(value.text)
        },
        singleLine = true,
        textStyle = TextStyle(
            color = Color(edit.was?.color ?: color.argb),
            fontSize = with(density) { size.toSp() },
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontStyle = FontStyle.Italic,
        ),
        cursorBrush = SolidColor(Color(edit.was?.color ?: color.argb)),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { viewModel.texts.placeText() }),
        modifier = Modifier
            .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
            .background(LocalReaderColors.current.markPaper.copy(alpha = 0.85f))
            .widthIn(min = with(density) { minWidth.toDp() }, max = with(density) { (box.width - left).toDp() })
            .focusRequester(focus)
            .semantics { contentDescription = label },
    )
    LaunchedEffect(edit) { focus.requestFocus() }
    // Its page goes (a turn, a half turn), or the reader goes: what I typed goes on the page, not away.
    DisposableEffect(edit) { onDispose { viewModel.texts.placeText() } }
}

/** How high the field is, as a part of the text's size: the text and the space above and below it. */
private const val FIELD_HEIGHT = 1.4f

private val markTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
}

/** Text [text] that starts at [at] on the screen, at the middle of its height, [size] high, in [argb]. */
private fun DrawScope.drawMarkText(text: String, at: Offset, size: Float, argb: Int) = drawIntoCanvas {
    markTextPaint.color = argb
    markTextPaint.textSize = size
    val metrics = markTextPaint.fontMetrics
    it.nativeCanvas.drawText(text, at.x, at.y - (metrics.ascent + metrics.descent) / 2, markTextPaint)
}

/**
 * Each of [pages] with its place in [box]. Enlarged as the reader shows the page image (MainActivity gives it the same
 * zoom). The drawn marks and the input use the same transform. With two pages, each in its own place in the box. They
 * enlarge as one sheet.
 */
private fun geometries(pages: List<PageOverlay>, box: IntSize, zoom: PageZoom) = if (box == IntSize.Zero) {
    emptyList()
} else {
    pages.map { page ->
        page.index to PageGeometry(
            page.area,
            page.bitmapWidth,
            page.bitmapHeight,
            page.slot?.width ?: box.width.toFloat(),
            page.slot?.height ?: box.height.toFloat(),
            zoom.scale,
            zoom.offset.x,
            zoom.offset.y,
            page.slot?.left ?: 0f,
            page.slot?.top ?: 0f,
            page.lineShape,
        )
    }
}

/** A line of a page shows only the marks on that line. */
private fun DrawScope.cutToItsLine(geometry: PageGeometry, draw: DrawScope.() -> Unit) {
    if (geometry.shape == null) return draw()
    val from = geometry.topLeft
    val to = geometry.bottomRight
    clipRect(from.x, from.y, to.x, to.y, block = draw)
}

/** The place on screen of [page] that shows [at]. Of the lines of a page, only the one with it, if on screen. */
private fun List<Pair<Int, PageGeometry>>.holding(page: Int, at: Point) =
    firstOrNull { (index, g) -> index == page && (g.shape == null || g.shows(g.toScreen(at))) }?.second

/** The symbols and texts of a page, but not the texts in [hidden]. */
private fun DrawScope.drawSymbols(marks: List<AnnotationSymbol>, geometry: PageGeometry, hidden: Set<String>) {
    marks.forEach { mark ->
        val at = geometry.toScreen(Point(mark.x, mark.y)).let { Offset(it.x, it.y) }
        val size = TEXT_SIZE * geometry.scale
        if (mark.isText && mark.id !in hidden) drawMarkText(mark.text.orEmpty(), at, size, mark.color)
        val symbol = Symbol.named(mark.symbol) ?: return@forEach
        drawSymbol(symbol, at, SYMBOL_SIZE * geometry.scale, Color(mark.color))
    }
}

/** Highlights multiply with the page below: yellow on the paper, and the notes stay black. */
private val underMusic = Paint().apply { blendMode = BlendMode.MULTIPLY }

/** The highlights first, under the music, then the pen's strokes over them. */
private fun android.graphics.Canvas.drawStrokes(
    strokes: List<Drawn>,
    renderer: CanvasStrokeRenderer,
    toScreen: Matrix,
) {
    val (highlights, pen) = strokes.partition { isHighlight(it.row.color) }
    if (highlights.isNotEmpty()) {
        // Only as large as the highlights: a layer of the whole screen on each frame of a zoom costs battery.
        val bounds = highlights.mapNotNull { it.stroke.shape.computeBoundingBox() }
            .fold(RectF()) { all, box -> all.apply { union(box.xMin, box.yMin, box.xMax, box.yMax) } }
        val layer = saveLayer(bounds, underMusic)
        highlights.forEach { renderer.draw(this, it.stroke, toScreen) }
        restoreToCount(layer)
    }
    pen.forEach { renderer.draw(this, it.stroke, toScreen) }
}

/**
 * The ends of [jumps] on page [index], with numbers in reading order. The jump and its destination have the same
 * number. [start] is a jump that I set on this page now, in the [color] of the pen.
 */
private fun DrawScope.drawJumps(
    jumps: List<AnnotationJump>,
    start: JumpStart?,
    index: Int,
    geometry: PageGeometry,
    color: PenColor,
) {
    fun end(isStart: Boolean, number: Int?, x: Float, y: Float, argb: Int) {
        val at = geometry.toScreen(Point(x, y))
        drawJumpEnd(isStart, number, Offset(at.x, at.y), SYMBOL_SIZE * geometry.scale, Color(argb))
    }
    jumps.forEachIndexed { i, jump ->
        if (jump.fromPage == index) end(true, i + 1, jump.fromX, jump.fromY, jump.color)
        if (jump.toPage == index) end(false, i + 1, jump.toX, jump.toY, jump.color)
    }
    start?.let { end(true, null, it.at.x, it.at.y, color.argb) }
}

/** The pen can write, because the stored marks of the score are in. Tests wait for it. TalkBack does not read it. */
internal val InkReady = SemanticsPropertyKey<Unit>("InkReady")
private var SemanticsPropertyReceiver.inkReady by InkReady

/**
 * Takes the pen (and a finger when I annotate) and draws as it moves, with low latency. Finished strokes go to
 * [viewModel]. It takes only the pointer that draws. It ignores a hand on the glass, and any finger when I do not
 * annotate, so the reader turns the page on a tap. While the pen draws, a touch next to it is not a tap.
 */
@Composable
private fun InkInput(
    pages: List<Pair<Int, PageGeometry>>,
    sideBySide: Boolean,
    viewModel: AnnotationViewModel,
    stamping: MutableState<Stamping?>,
) {
    val annotating by viewModel.annotating.collectAsStateWithLifecycle()
    val current by rememberUpdatedState(Shown(pages, sideBySide, annotating))
    val invert by rememberUpdatedState(LocalInvert.current)
    var view by remember { mutableStateOf<InProgressStrokesView?>(null) }
    // The page where each stroke started. Ink reports a finished stroke a frame or more later, possibly after a turn.
    val startedOn = remember { mutableMapOf<InProgressStrokeId, Int>() }
    // Each stroke that I lifted and that ink did not deliver yet: its brush and points. They make it if ink does not.
    val lifted = remember { mutableMapOf<InProgressStrokeId, Pair<Brush, StrokeInputBatch>>() }
    // The view can go (a turn into a half view, a rotation, I leave the reader) before ink delivers a stroke that I
    // just lifted. Volti keeps the stroke anyway, and does not lose it with the view.
    DisposableEffect(viewModel) {
        onDispose {
            traceKept(lifted.size)
            lifted.forEach { (id, made) ->
                startedOn.remove(id)?.let { viewModel.finished(it, Stroke(made.first, made.second)) }
            }
        }
    }

    AndroidView(
        factory = { context ->
            InProgressStrokesView(context).apply {
                addFinishedStrokesListener(object : InProgressStrokesFinishedListener {
                    override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
                        Diagnostics.trace("Ink hands over ${strokes.keys.joinToString { traceId(it) }}")
                        // Into the drawn strokes in the same frame that it leaves this view. Thus there is no flicker.
                        // With the brush that I chose: with white on black, the wet ink had the colour as it shows.
                        strokes.forEach { (id, stroke) ->
                            val made = lifted[id]?.first?.let(stroke::copy) ?: stroke
                            startedOn.remove(id)?.let { viewModel.finished(it, made) }
                        }
                        lifted -= strokes.keys
                        removeFinishedStrokes(strokes.keys)
                    }
                })
                // Make its drawing surface now, not at the first stroke. A new surface takes a moment. A stroke that
                // starts before then is never drawn, so it never finishes either.
                eagerInit()
                traceAttach(this)
            }.also { view = it }
        },
        modifier = Modifier.fillMaxSize().semantics { inkReady = Unit },
    )
    stamping.value?.let { StampPreview(it, pages, viewModel) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            // When I annotate, a stroke from the edge of the screen draws, and does not go Back. Done leaves.
            .then(if (annotating) Modifier.systemGestureExclusion() else Modifier)
            .pointerInput(viewModel) {
                val pen = PenGesture(
                    viewModel,
                    startedOn,
                    lifted,
                    stamping,
                    this,
                    viewConfiguration.longPressTimeoutMillis,
                ) { invert }
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        // The system cancelled the touch (a palm on the glass, the pen as it lands). Compose sends that
                        // as a release of its own, without a motion event. Every real release has one.
                        val cancelled = event.motionEvent == null && event.changes.none { it.pressed }
                        pen.keepFromReader(event)
                        val ink = view ?: continue
                        pen.follow(event, ink, current, cancelled)
                    }
                }
            },
    )
}

/** The symbol, end of a jump or text in [stamping], where it will land as the pen lifts. */
@Composable
private fun StampPreview(stamping: Stamping, pages: List<Pair<Int, PageGeometry>>, viewModel: AnnotationViewModel) {
    val (page, at, tool, mark) = stamping
    val geometry = pages.holding(page, at) ?: return
    val color by viewModel.color.collectAsStateWithLifecycle()
    val jumpStart by viewModel.jumpStart.collectAsStateWithLifecycle()
    Canvas(modifier = Modifier.fillMaxSize()) {
        val on = Offset(geometry.toScreen(at).x, geometry.toScreen(at).y)
        val size = SYMBOL_SIZE * geometry.scale
        if (mark != null) {
            drawMarkText(mark.text.orEmpty(), on, TEXT_SIZE * geometry.scale, mark.color)
        } else if (tool is Tool.Stamp) {
            drawSymbol(tool.symbol, on, size, Color(color.argb))
        } else {
            drawJumpEnd(start = jumpStart == null, null, on, size, Color(color.argb))
        }
    }
}

/**
 * The gestures of the pen on a page, one after the other. It knows which pointer draws, erases or places a symbol,
 * and what of it the reader can still see. There is one for as long as the page takes input.
 */
private class PenGesture(
    private val viewModel: AnnotationViewModel,
    private val startedOn: MutableMap<InProgressStrokeId, Int>,
    private val lifted: MutableMap<InProgressStrokeId, Pair<Brush, StrokeInputBatch>>,
    private val stamping: MutableState<Stamping?>,
    private val density: Density,
    private val longPress: Long,
    private val invert: () -> Float?,
) {
    private val batch = MutableStrokeInputBatch()

    // The whole stroke until now, and its brush. Volti keeps it if the page goes before ink delivers it.
    private var drawn = MutableStrokeInputBatch()
    private var brush: Brush? = null
    private var active: PointerId? = null
    private var stroke: InProgressStrokeId? = null
    private var erasing = false
    private var started = 0L

    // A symbol goes on the page when the touch lifts, not when it lands. A second finger after it is a zoom.
    private var byFinger = false

    // With the Text tool: where a tap types, the text under the touch, and where the touch grabbed it.
    private var typing: Point? = null
    private var grabbed: AnnotationSymbol? = null
    private var grabAt = Point(0f, 0f)

    // After the pen touches, the whole gesture belongs to the pen until every pointer is up. Nothing in it can
    // turn the page, also a hand that stays on the glass after the pen lifts.
    private var claimed = false

    // The pointers that went down since then. When the pen lifts, the system can return a hand on the glass
    // as a new pointer that never went down. That pointer still belongs to the gesture of the pen. It is not a tap.
    private val fresh = mutableSetOf<PointerId>()

    /** [brush] as it shows. The view of the wet ink is outside the shader of white on black, so it gets the colour. */
    private fun wet(brush: Brush) =
        invert()?.let { brush.copyWithColorIntArgb(invertedArgb(brush.colorIntArgb, it)) } ?: brush

    /** Takes from [event] what must not turn the page. While the gesture belongs to the pen, it takes all of it. */
    fun keepFromReader(event: PointerEvent) {
        if (claimed) {
            event.changes.forEach { it.consume() }
            if (event.changes.none { it.pressed }) {
                claimed = false
                fresh.clear()
            }
        } else {
            event.changes.forEach { change ->
                when {
                    // A real touch-down comes as a Press. The returned pointer starts in a Move.
                    change.changedToDownIgnoreConsumed() && event.type == PointerEventType.Press ->
                        fresh +=
                            change.id

                    change.id !in fresh -> change.consume()
                }
                if (!change.pressed) fresh -= change.id
            }
        }
    }

    // The page that the gesture started on, as it lay then. With two pages, the one under the pen as it lands.
    private var on: Pair<Int, PageGeometry>? = null

    // In the view of the lines: how high and low on screen the lines of that page are. A mark stays on them.
    private var within: ClosedFloatingPointRange<Float>? = null

    /**
     * Draws, erases or places a symbol with [event] into [ink], on the pages as [current] has them now. [cancelled]:
     * none.
     */
    fun follow(event: PointerEvent, ink: InProgressStrokesView, current: Shown, cancelled: Boolean) {
        val id = active
        if (id == null) {
            start(event, ink, current)
            return
        }
        // The page where it started, also when the pen goes over the page beside it.
        val (index, g) = checkNotNull(on)
        // A turn under the pen. A stroke goes on where it started. Volti drops anything else: I cannot see it land.
        val gone = current.pages.none { it == on }
        val change = event.changes.firstOrNull { it.id == id }
        when {
            cancelled || (gone && stroke == null) -> noMark(ink)
            byFinger && event.changes.count { it.type == PointerType.Touch && it.pressed } >= 2 -> noMark(ink)
            change == null || !change.pressed -> lift(change, ink, index, g)
            else -> move(change, ink, index, g)
        }
    }

    /** The pen, or a finger when I annotate, goes down. From here, the gesture belongs to the pen. */
    private fun start(event: PointerEvent, ink: InProgressStrokesView, current: Shown) {
        val down = downOf(event, current.fingerDraws) ?: return // Not ours. The reader turns the page.
        val (index, g) = current.pageAt(down.position) ?: return
        on = index to g
        within = g.shape?.let {
            val lines = current.pages.filter { it.first == index }.map { it.second }
            // Just inside, so that the edge still counts as on the line.
            lines.minOf { it.topLeft.y } + 1f..lines.maxOf { it.bottomRight.y } - 1f
        }
        active = down.id
        byFinger = down.type == PointerType.Touch
        claimed = true
        event.changes.forEach { it.consume() } // A hand that is already down is not a tap now.
        started = down.uptimeMillis
        // The pen's rubber end, its button held, or the rubber picked in the toolbar.
        erasing = down.type == PointerType.Eraser || event.buttons.isSecondaryPressed ||
            viewModel.tool.value == Tool.Eraser
        val stamp = viewModel.tool.value.takeIf { it is Tool.Stamp || it == Tool.Jump }
        if (erasing) {
            viewModel.eraser.start()
            viewModel.eraser.at(index, pagePoint(g, down.position))
        } else if (viewModel.tool.value == Tool.Text) {
            // A tap while I type places that text. It does not open another. Placed first, so I grab it as it is.
            val placing = viewModel.editing.value != null
            viewModel.texts.placeText()
            grabAt = pagePoint(g, down.position)
            grabbed = viewModel.texts.textAt(index, grabAt).takeUnless { placing }
            typing = stampPoint(g, down.position).takeUnless { placing } // Typed as it lifts.
        } else if (stamp != null) {
            stamping.value = Stamping(index, stampPoint(g, down.position), stamp) // Placed as it lifts.
        } else {
            val first = input(g, down.position, down.uptimeMillis, down)
            val brush = viewModel.brush(stylus = !byFinger).also { brush = it }
            drawn = MutableStrokeInputBatch() // A new one. The last one can still wait in lifted.
            drawn.add(first)
            stroke = ink.startStroke(first, wet(brush), g.pageToScreen()).also {
                startedOn[it] = index
                Diagnostics.trace(
                    "Stroke ${traceId(it)} starts on page ${index + 1}, ${if (byFinger) "finger" else "pen"}",
                )
            }
        }
        down.consume()
    }

    /** The pen, or a finger when [fingerDraws], that lands in [event]. */
    private fun downOf(event: PointerEvent, fingerDraws: Boolean) = event.changes.firstOrNull { change ->
        if (change.type == PointerType.Stylus || change.type == PointerType.Eraser) {
            // Also when consumed. While a hand stays on the glass, the gesture still belongs to the pen. This layer
            // took the next touch-down of the pen from the reader itself. Only a real touch-down, a Press.
            change.changedToDownIgnoreConsumed() && event.type == PointerEventType.Press
        } else {
            // Not a hand that the system returned after the pen. This layer kept it from the reader. No mark.
            fingerDraws && change.changedToDown()
        }
    }

    /** A second finger next to the one drawing. */
    private fun noMark(ink: InProgressStrokesView) {
        // A second finger (the reader zooms) or a cancelled touch. This stroke or symbol was not a mark.
        if (erasing) viewModel.eraser.end() else stroke?.let { cancel(ink, it) }
        end()
    }

    /** The drawing pointer lifted, or gone ([change] null). */
    private fun lift(change: PointerInputChange?, ink: InProgressStrokesView, index: Int, g: PageGeometry) {
        // Lifted (or gone). The stroke ends here, also when other pointers still touch.
        // Where it lifts, because the resampled moves of a device can be behind the finger (on Android 17 also ahead).
        val typed = typing
        if (change != null && typed != null) {
            val dragged = stamping.value
            if (dragged?.mark != null) {
                viewModel.texts.moveText(
                    dragged.mark,
                    dragged.at,
                )
            } else {
                viewModel.texts.tapText(index, typed, grabbed)
            }
        } else if (change != null) {
            stamping.value?.let { (_, _, tool) ->
                val at = stampPoint(g, change.position)
                if (tool is Tool.Stamp) viewModel.place(index, at, tool.symbol) else viewModel.placeJump(index, at)
            }
        }
        if (erasing) {
            viewModel.eraser.end()
        } else {
            stroke?.let { s ->
                if (change != null) {
                    val last = input(g, change.position, change.uptimeMillis, change)
                    ink.finishStroke(last, s)
                    Diagnostics.trace("Stroke ${traceId(s)} lifted")
                    keep(last)
                    // Only kept. It is a stroke only if ink never delivers it, not in the frame that must not flicker.
                    brush?.let { lifted[s] = it to drawn }
                    // Ink can stall while the screen stands still, and then my mark stays away (#5). A redraw frees it.
                    ink.invalidate()
                    ink.postDelayed({ keepIfHeld(s, ink) }, KEEP_HELD_MS)
                } else {
                    cancel(ink, s)
                }
            }
        }
        change?.consume()
        end()
    }

    /** Ink still holds the stroke: I keep it without ink, so that it is not only in memory. */
    private fun keepIfHeld(id: InProgressStrokeId, ink: InProgressStrokesView) {
        // While I write on, ink holds every stroke of the group back. That is not a stall: look again later.
        if (stroke != null) {
            ink.postDelayed({ keepIfHeld(id, ink) }, KEEP_HELD_MS)
            return
        }
        val (brush, points) = lifted.remove(id) ?: return
        Diagnostics.trace("Stroke ${traceId(id)} held by ink, kept")
        startedOn.remove(id)?.let { viewModel.finished(it, Stroke(brush, points)) }
    }

    /** A stroke that is no mark: ink never hands it on, so nothing else takes it out of [startedOn]. */
    private fun cancel(ink: InProgressStrokesView, stroke: InProgressStrokeId) {
        Diagnostics.trace("Stroke ${traceId(stroke)} cancelled")
        ink.cancelStroke(stroke)
        startedOn -= stroke
    }

    /** The drawing pointer moved. The stroke, the rubber or the symbol follows it. */
    private fun move(change: PointerInputChange, ink: InProgressStrokesView, index: Int, g: PageGeometry) {
        val mark = grabbed
        if (typing == null) {
            stamping.value?.let { stamping.value = it.copy(at = stampPoint(g, change.position)) }
        } else if (mark != null && change.uptimeMillis - started >= longPress) {
            // A long press drags the text, from where the touch grabbed it.
            val now = pagePoint(g, change.position)
            stamping.value = Stamping(
                index,
                Point(mark.x + now.x - grabAt.x, mark.y + now.y - grabAt.y),
                Tool.Text,
                mark,
            )
        }
        if (erasing) {
            (change.historical.map { it.position } + change.position).forEach {
                viewModel.eraser.at(
                    index,
                    pagePoint(g, it),
                )
            }
        } else {
            stroke?.let { s ->
                batch.clear()
                // An event can repeat its last historical point as the current one. Ink refuses the
                // same point twice, and the pen would crash the reader mid-stroke.
                (
                    change.historical.map { held(it.position) to it.uptimeMillis } +
                        (held(change.position) to change.uptimeMillis)
                    )
                    .distinct()
                    .forEach { (position, time) -> batch.add(input(g, position, time, change)) }
                ink.addToStroke(batch, s)
                for (i in 0 until batch.size) keep(batch.get(i))
            }
        }
        change.consume()
    }

    /**
     * [input] into the stroke as I keep it. Ink would refuse a point at the same place and time as the one before,
     * and the reader would crash mid-stroke. Ink takes it from the next move, but a separate batch does not. So Volti
     * leaves it out.
     */
    private fun keep(input: StrokeInput) {
        val before = drawn.get(drawn.size - 1)
        val same = before.x == input.x && before.y == input.y && before.elapsedTimeMillis == input.elapsedTimeMillis
        if (!same) drawn.add(input)
    }

    /** Nothing draws now. The next pen or finger down starts again from the beginning. */
    private fun end() {
        active = null
        on = null
        within = null
        stroke = null
        stamping.value = null
        erasing = false
        typing = null
        grabbed = null
    }

    /** A point of the stroke, on the page, timed from the stroke's start. */
    private fun input(g: PageGeometry, position: Offset, time: Long, change: PointerInputChange) = StrokeInput().apply {
        val page = pagePoint(g, position)
        val touch = change.type == PointerType.Touch
        update(
            page.x,
            page.y,
            (time - started).coerceAtLeast(0),
            if (touch) InputToolType.TOUCH else InputToolType.STYLUS,
            // Most screens do not measure the pressure of a finger, so ink draws it evenly.
            pressure = if (touch) {
                change.pressure.coerceIn(
                    0f,
                    1f,
                )
            } else {
                penPressure(change.pressure)
            },
        )
    }

    /** Where on the page [position] on the screen is. */
    private fun pagePoint(g: PageGeometry, position: Offset) = g.toPage(Point(position.x, held(position).y))

    private fun held(position: Offset) = within?.let { Offset(position.x, position.y.coerceIn(it)) } ?: position

    /** Where a symbol lands for a touch at [position]. */
    private fun stampPoint(g: PageGeometry, position: Offset) = pagePoint(
        g,
        // Above a finger, because the finger would hide it. At the tip of the pen.
        if (byFinger) position - Offset(0f, with(density) { FINGER_LIFT.toPx() }) else position,
    )
}

/** The [pages] that take input, each with its place on screen. [fingerDraws]: when I annotate. */
private class Shown(val pages: List<Pair<Int, PageGeometry>>, val sideBySide: Boolean, val fingerDraws: Boolean) {
    /**
     * The page that a pen at [position] marks. One page takes the whole screen. Of two, the one under the pen. Not the
     * surround, nor a page that Volti could not render: that page has no marks.
     */
    fun pageAt(position: Offset): Pair<Int, PageGeometry>? = if (sideBySide) {
        pages.firstOrNull { it.second.shows(Point(position.x, position.y)) }
    } else {
        pages.first()
    }
}

/** The symbol (or end of a jump) that I place on [page], or the text [mark] that I drag, and where it will land. */
private data class Stamping(val page: Int, val at: Point, val tool: Tool, val mark: AnnotationSymbol? = null)

/** How far above a finger a symbol lands: about a centimetre, clear of the fingertip. */
private val FINGER_LIFT = 56.dp

/** For the trace (#5): a page that draws another number of strokes than before. Not each frame. */
private fun MutableMap<Int, Int>.trace(page: Int, strokes: List<*>?, annotating: Boolean) {
    val count = strokes?.size ?: 0
    if (put(page, count) != count) Diagnostics.trace("Page ${page + 1} draws $count strokes, annotating $annotating")
}

/** For the trace (#5): strokes that ink did not hand over before its view went. Volti keeps them. */
private fun traceKept(count: Int) {
    if (count > 0) Diagnostics.trace("Ink view goes; Volti keeps $count strokes that ink did not hand over")
}

/** How long after I stop writing a stroke may stay with ink before Volti keeps it itself. */
private const val KEEP_HELD_MS = 1_000L

/** A short name for a stroke in the trace (#5): the same stroke has the same name from start to hand-over. */
private fun traceId(stroke: InProgressStrokeId) = Integer.toHexString(System.identityHashCode(stroke))

/** For the trace (#5): whether ink's live layer is on the screen, and how large. */
private fun traceAttach(view: View) {
    view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            // After its first layout, when it has its size.
            v.post {
                Diagnostics.trace(
                    "Ink view on screen, ${v.width} x ${v.height}, hardware ${v.isHardwareAccelerated}",
                )
            }
        }

        override fun onViewDetachedFromWindow(v: View) = Diagnostics.trace("Ink view off screen")
    })
}
