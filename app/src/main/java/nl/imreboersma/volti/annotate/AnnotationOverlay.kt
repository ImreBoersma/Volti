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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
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

private fun PageGeometry.pageToScreen() = Matrix().apply { setValues(pageToScreenValues() + floatArrayOf(0f, 0f, 1f)) }

/**
 * A page's annotations, over the page as the reader shows it. A whole page also takes input: a pen draws (its rubber
 * end, or its button held, erases), and while annotating a finger does too; any other touch goes on to the reader,
 * which turns the page. In a half turn, annotations show but don't take input.
 */
@Composable
fun PageAnnotations(page: PageOverlay, viewModel: AnnotationViewModel, zoom: PageZoom) {
    val strokes by viewModel.strokes.collectAsStateWithLifecycle()
    val symbols by viewModel.symbols.collectAsStateWithLifecycle()
    val jumps by viewModel.jumps.collectAsStateWithLifecycle()
    val jumpStart by viewModel.jumpStart.collectAsStateWithLifecycle()
    val color by viewModel.color.collectAsStateWithLifecycle()
    val annotating by viewModel.annotating.collectAsStateWithLifecycle()
    // The whole page again when I stop annotating, and on a turn (also a half one): a new page starts whole.
    LaunchedEffect(annotating) { if (!annotating) zoom.reset() }
    LaunchedEffect(page.index, page.region) {
        zoom.reset()
        zoom.allow(whole = page.region == Region.Whole)
    }
    var box by remember { mutableStateOf(IntSize.Zero) }
    // Enlarged as the reader shows the page image (MainActivity gives it the same zoom): marks drawn and input read
    // through the same transform.
    val geometry = remember(page, box, zoom.scale, zoom.offset) {
        if (box == IntSize.Zero) {
            null
        } else {
            PageGeometry(
                page.area,
                page.bitmapWidth,
                page.bitmapHeight,
                box.width.toFloat(),
                box.height.toFloat(),
                zoom.scale,
                zoom.offset.x,
                zoom.offset.y,
            )
        }
    }
    val renderer = remember { CanvasStrokeRenderer.create() }
    val zoomedIn = stringResource(R.string.zoomed_in)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .semantics { if (zoom.zoomed) stateDescription = zoomedIn },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val toScreen = geometry?.pageToScreen() ?: return@Canvas
            drawIntoCanvas { canvas ->
                // The renderer draws in the canvas's own coordinates; the transform only tells it the resolution.
                canvas.nativeCanvas.withMatrix(toScreen) {
                    strokes[page.index]?.forEach { renderer.draw(this, it.stroke, toScreen) }
                }
            }
            symbols[page.index]?.forEach { mark ->
                val symbol = Symbol.named(mark.symbol) ?: return@forEach
                val at = geometry.toScreen(Point(mark.x, mark.y))
                drawSymbol(symbol, Offset(at.x, at.y), SYMBOL_SIZE * geometry.scale, Color(mark.color))
            }
            drawJumps(jumps, jumpStart?.takeIf { it.page == page.index }, page.index, geometry, color)
        }
        // Input only once the score's identity and its stored strokes are here: a stroke before then would be lost.
        val ready by viewModel.ready.collectAsStateWithLifecycle()
        if (page.region == Region.Whole && geometry != null && ready) InkInput(page.index, geometry, viewModel)
    }
}

/**
 * The ends of [jumps] on page [index], numbered in reading order: the jump and where it goes carry the same number.
 * [start]: one being set on this page, in the pen's [color].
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

/** The pen can write: the score's stored marks are in. For tests to wait on; TalkBack doesn't read it. */
internal val InkReady = SemanticsPropertyKey<Unit>("InkReady")
private var SemanticsPropertyReceiver.inkReady by InkReady

/**
 * Takes the pen (and, while annotating, a finger) and draws as it moves, low-latency; finished strokes go to
 * [viewModel]. Only the pointer that draws is taken: a hand resting on the glass, or any finger while not annotating,
 * is left alone, and the reader turns the page on a tap. While the pen draws, a touch beside it is no tap.
 */
@Composable
private fun InkInput(pageIndex: Int, geometry: PageGeometry, viewModel: AnnotationViewModel) {
    val annotating by viewModel.annotating.collectAsStateWithLifecycle()
    val current by rememberUpdatedState(Triple(pageIndex, geometry, annotating))
    var view by remember { mutableStateOf<InProgressStrokesView?>(null) }
    // The page each stroke was started on: ink reports a stroke finished a frame or more later, maybe after a turn.
    val startedOn = remember { mutableMapOf<InProgressStrokeId, Int>() }
    // Each stroke I lifted that ink hasn't handed on yet: its brush and points, to make it from if ink never does.
    val lifted = remember { mutableMapOf<InProgressStrokeId, Pair<Brush, StrokeInputBatch>>() }
    // The symbol (or end of a jump) being placed, where it will land: it follows the finger or pen until it lifts.
    val stamping = remember { mutableStateOf<Pair<Point, Tool>?>(null) }
    // Going (a turn into a half view, a rotation, leaving the reader) before ink handed on a stroke I just lifted:
    // it is kept all the same, not lost with the view.
    DisposableEffect(viewModel) {
        onDispose {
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
                        // Into the drawn strokes in the same frame it leaves this view: no flicker.
                        strokes.forEach { (id, stroke) -> startedOn.remove(id)?.let { viewModel.finished(it, stroke) } }
                        lifted -= strokes.keys
                        removeFinishedStrokes(strokes.keys)
                    }
                })
                // Its drawing surface set up now, not at the first stroke: a surface takes a moment to be created, and
                // a stroke started before then is never drawn, so it never finishes either.
                eagerInit()
            }.also { view = it }
        },
        modifier = Modifier.fillMaxSize().semantics { inkReady = Unit },
    )
    stamping.value?.let { (at, tool) ->
        val color by viewModel.color.collectAsStateWithLifecycle()
        val jumpStart by viewModel.jumpStart.collectAsStateWithLifecycle()
        Canvas(modifier = Modifier.fillMaxSize()) {
            val on = Offset(geometry.toScreen(at).x, geometry.toScreen(at).y)
            val size = SYMBOL_SIZE * geometry.scale
            if (tool is Tool.Stamp) {
                drawSymbol(tool.symbol, on, size, Color(color.argb))
            } else {
                drawJumpEnd(start = jumpStart == null, null, on, size, Color(color.argb))
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            // While annotating, a stroke from the very edge of the screen draws instead of going Back. Done leaves.
            .then(if (annotating) Modifier.systemGestureExclusion() else Modifier)
            .pointerInput(viewModel) {
                val pen = PenGesture(viewModel, startedOn, lifted, stamping, density = this)
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        // The system took the touch back (a palm on the glass, the pen landing): Compose hands that
                        // on as a release of its own, made up without a motion event. Every real release has one.
                        val cancelled = event.motionEvent == null && event.changes.none { it.pressed }
                        pen.keepFromReader(event)
                        val ink = view ?: continue
                        pen.follow(event, ink, current, cancelled)
                    }
                }
            },
    )
}

/**
 * The pen's gestures on a page, one after another: which pointer draws, erases or places a symbol, and what of it the
 * reader may still see. One for as long as the page takes input.
 */
private class PenGesture(
    private val viewModel: AnnotationViewModel,
    private val startedOn: MutableMap<InProgressStrokeId, Int>,
    private val lifted: MutableMap<InProgressStrokeId, Pair<Brush, StrokeInputBatch>>,
    private val stamping: MutableState<Pair<Point, Tool>?>,
    private val density: Density,
) {
    private val batch = MutableStrokeInputBatch()

    // The whole stroke so far, and its brush: to keep it if the page goes before ink hands it on.
    private var drawn = MutableStrokeInputBatch()
    private var brush: Brush? = null
    private var active: PointerId? = null
    private var stroke: InProgressStrokeId? = null
    private var erasing = false
    private var started = 0L

    // A symbol is placed when the touch lifts, not when it lands: a second finger after it is a zoom.
    private var byFinger = false

    // Once the pen is down, the whole gesture is the pen's: nothing in it may turn the page, also a hand
    // that is still on the glass after the pen lifts. Until every pointer is up.
    private var claimed = false

    // Pointers seen going down since: when the pen lifts, the system may hand a hand still on the glass
    // back as a new pointer that never went down. That is the pen's gesture still, not a tap.
    private val fresh = mutableSetOf<PointerId>()

    /** Takes from [event] what must not turn the page: all of it while the gesture is the pen's. */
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
                    // A real touch-down comes as a Press; the handed-back pointer starts in a Move.
                    change.changedToDownIgnoreConsumed() && event.type == PointerEventType.Press ->
                        fresh +=
                            change.id

                    change.id !in fresh -> change.consume()
                }
                if (!change.pressed) fresh -= change.id
            }
        }
    }

    /** Draws, erases or places a symbol with [event] into [ink], on the page, as [current] has it now; [cancelled]: none. */
    fun follow(
        event: PointerEvent,
        ink: InProgressStrokesView,
        current: Triple<Int, PageGeometry, Boolean>,
        cancelled: Boolean,
    ) {
        val (index, g, fingerDraws) = current
        val id = active
        if (id == null) {
            start(event, ink, index, g, fingerDraws)
            return
        }
        val change = event.changes.firstOrNull { it.id == id }
        when {
            cancelled -> noMark(ink)
            byFinger && event.changes.count { it.type == PointerType.Touch && it.pressed } >= 2 -> noMark(ink)
            change == null || !change.pressed -> lift(change, ink, index, g)
            else -> move(change, ink, index, g)
        }
    }

    /** The pen, or a finger while annotating, going down: from here the gesture is the pen's. */
    private fun start(
        event: PointerEvent,
        ink: InProgressStrokesView,
        index: Int,
        g: PageGeometry,
        fingerDraws: Boolean,
    ) {
        val down = event.changes.firstOrNull { change ->
            if (change.type == PointerType.Stylus || change.type == PointerType.Eraser) {
                // Also when consumed: while a hand stays on the glass the gesture is still the pen's, and this layer
                // took the pen's next touch-down from the reader itself. Only a real touch-down, a Press.
                change.changedToDownIgnoreConsumed() && event.type == PointerEventType.Press
            } else {
                // Not a hand the system gave back after the pen, which this layer kept from the reader: no mark.
                fingerDraws && change.changedToDown()
            }
        } ?: return // Not ours: the reader turns the page.
        active = down.id
        byFinger = down.type == PointerType.Touch
        claimed = true
        event.changes.forEach { it.consume() } // A hand already down is no tap any more.
        started = down.uptimeMillis
        // The pen's rubber end, its button held, or the rubber picked in the toolbar.
        erasing = down.type == PointerType.Eraser || event.buttons.isSecondaryPressed ||
            viewModel.tool.value == Tool.Eraser
        val stamp = viewModel.tool.value.takeIf { it is Tool.Stamp || it == Tool.Jump }
        if (erasing) {
            viewModel.eraser.start()
            viewModel.eraser.at(index, pagePoint(g, down.position))
        } else if (stamp != null) {
            stamping.value = stampPoint(g, down.position) to stamp // Placed as it lifts.
        } else {
            val first = input(g, down.position, down.uptimeMillis, down)
            val brush = viewModel.brush(stylus = !byFinger).also { brush = it }
            drawn = MutableStrokeInputBatch() // A new one: the last may still wait in lifted.
            drawn.add(first)
            stroke = ink.startStroke(first, brush, g.pageToScreen()).also { startedOn[it] = index }
        }
        down.consume()
    }

    /** A second finger next to the one drawing. */
    private fun noMark(ink: InProgressStrokesView) {
        // A second finger (the reader zooms) or a cancelled touch: this stroke or symbol was no mark.
        if (erasing) viewModel.eraser.end() else stroke?.let { cancel(ink, it) }
        end()
    }

    /** The drawing pointer lifted, or gone ([change] null). */
    private fun lift(change: PointerInputChange?, ink: InProgressStrokesView, index: Int, g: PageGeometry) {
        // Lifted (or gone): the stroke ends here, whatever other pointers still touch.
        // Where it lifts: a device's resampled moves can lag behind the finger.
        if (change != null) {
            stamping.value?.let { (_, tool) ->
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
                    keep(last)
                    // Only kept: made into a stroke only if ink never hands it on, not in the frame that must not flicker.
                    brush?.let { lifted[s] = it to drawn }
                } else {
                    cancel(ink, s)
                }
            }
        }
        change?.consume()
        end()
    }

    /** A stroke that is no mark: ink never hands it on, so nothing else takes it out of [startedOn]. */
    private fun cancel(ink: InProgressStrokesView, stroke: InProgressStrokeId) {
        ink.cancelStroke(stroke)
        startedOn -= stroke
    }

    /** The drawing pointer moved: the stroke, the rubber or the symbol follows it. */
    private fun move(change: PointerInputChange, ink: InProgressStrokesView, index: Int, g: PageGeometry) {
        stamping.value?.let { (_, tool) -> stamping.value = stampPoint(g, change.position) to tool }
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
                // An event can repeat its last historical point as the current one; ink refuses the
                // same point twice, and the pen would crash the reader mid-stroke.
                (
                    change.historical.map { it.position to it.uptimeMillis } +
                        (change.position to change.uptimeMillis)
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
     * [input] into the stroke as I keep it. A point at the same place and time as the one before would be refused,
     * and crash the reader mid-stroke: ink takes it from the next move, a batch of its own does not. It is left out.
     */
    private fun keep(input: StrokeInput) {
        val before = drawn.get(drawn.size - 1)
        val same = before.x == input.x && before.y == input.y && before.elapsedTimeMillis == input.elapsedTimeMillis
        if (!same) drawn.add(input)
    }

    /** Nothing drawing any more: the next pen or finger down starts afresh. */
    private fun end() {
        active = null
        stroke = null
        stamping.value = null
        erasing = false
    }

    /** A point of the stroke, on the page, timed from the stroke's start. */
    private fun input(g: PageGeometry, position: Offset, time: Long, change: PointerInputChange) = StrokeInput().apply {
        val page = g.toPage(Point(position.x, position.y))
        val touch = change.type == PointerType.Touch
        update(
            page.x,
            page.y,
            (time - started).coerceAtLeast(0),
            if (touch) InputToolType.TOUCH else InputToolType.STYLUS,
            // A finger's pressure isn't measured on most screens: ink draws it evenly.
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
    private fun pagePoint(g: PageGeometry, position: Offset) = g.toPage(Point(position.x, position.y))

    /** Where a symbol lands for a touch at [position]. */
    private fun stampPoint(g: PageGeometry, position: Offset) = pagePoint(
        g,
        // Above a finger, which would hide it; right at the pen's tip.
        if (byFinger) position - Offset(0f, with(density) { FINGER_LIFT.toPx() }) else position,
    )
}

/** How far above a finger a symbol is placed: about a centimetre, clear of the fingertip. */
private val FINGER_LIFT = 56.dp
