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
        }
        // Input only once the score's identity and its stored strokes are here: a stroke before then would be lost.
        val ready by viewModel.ready.collectAsStateWithLifecycle()
        if (page.region == Region.Whole && geometry != null && ready) InkInput(page.index, geometry, viewModel)
    }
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
    // The symbol being placed, where it will land: it follows the finger or pen until it lifts.
    var stamping by remember { mutableStateOf<Pair<Point, Symbol>?>(null) }

    AndroidView(
        factory = { context ->
            InProgressStrokesView(context).apply {
                addFinishedStrokesListener(object : InProgressStrokesFinishedListener {
                    override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
                        // Into the drawn strokes in the same frame it leaves this view: no flicker.
                        strokes.forEach { (id, stroke) -> startedOn.remove(id)?.let { viewModel.finished(it, stroke) } }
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
    stamping?.let { (at, symbol) ->
        val color by viewModel.color.collectAsStateWithLifecycle()
        Canvas(modifier = Modifier.fillMaxSize()) {
            val on = geometry.toScreen(at)
            drawSymbol(symbol, Offset(on.x, on.y), SYMBOL_SIZE * geometry.scale, Color(color.argb))
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            // While annotating, a stroke from the very edge of the screen draws instead of going Back. Done leaves.
            .then(if (annotating) Modifier.systemGestureExclusion() else Modifier)
            .pointerInput(viewModel) {
                val batch = MutableStrokeInputBatch()
                awaitPointerEventScope {
                    var active: PointerId? = null
                    var stroke: InProgressStrokeId? = null
                    var erasing = false
                    var started = 0L
                    // A symbol is placed when the touch lifts, not when it lands: a second finger after it is a zoom.
                    var byFinger = false
                    // Once the pen is down, the whole gesture is the pen's: nothing in it may turn the page, also a hand
                    // that is still on the glass after the pen lifts. Until every pointer is up.
                    var claimed = false
                    // Pointers seen going down since: when the pen lifts, the system may hand a hand still on the glass
                    // back as a new pointer that never went down. That is the pen's gesture still, not a tap.
                    val fresh = mutableSetOf<PointerId>()
                    while (true) {
                        val event = awaitPointerEvent()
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
                        val (index, g, fingerDraws) = current
                        val ink = view ?: continue
                        fun input(position: Offset, time: Long, change: PointerInputChange) = StrokeInput().apply {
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
                        fun pagePoint(position: Offset) = g.toPage(Point(position.x, position.y))

                        // Above a finger, which would hide it; right at the pen's tip.
                        fun stampPoint(position: Offset) = pagePoint(
                            if (byFinger) position - Offset(0f, FINGER_LIFT.toPx()) else position,
                        )

                        val id = active
                        if (id == null) {
                            val down = event.changes.firstOrNull { change ->
                                change.changedToDown() &&
                                    (
                                        change.type == PointerType.Stylus || change.type == PointerType.Eraser ||
                                            fingerDraws
                                        )
                            } ?: continue // Not ours: the reader turns the page.
                            active = down.id
                            byFinger = down.type == PointerType.Touch
                            claimed = true
                            event.changes.forEach { it.consume() } // A hand already down is no tap any more.
                            started = down.uptimeMillis
                            // The pen's rubber end, its button held, or the rubber picked in the toolbar.
                            erasing = down.type == PointerType.Eraser || event.buttons.isSecondaryPressed ||
                                viewModel.tool.value == Tool.Eraser
                            val stamp = viewModel.tool.value as? Tool.Stamp
                            if (erasing) {
                                viewModel.eraseStart()
                                viewModel.eraseAt(index, pagePoint(down.position))
                            } else if (stamp != null) {
                                stamping = stampPoint(down.position) to stamp.symbol // Placed as it lifts.
                            } else {
                                stroke = ink.startStroke(
                                    input(down.position, down.uptimeMillis, down),
                                    viewModel.brush(stylus = !byFinger),
                                    g.pageToScreen(),
                                )
                                    .also { startedOn[it] = index }
                            }
                            down.consume()
                            continue
                        }
                        val change = event.changes.firstOrNull { it.id == id }
                        if (byFinger && event.changes.count { it.type == PointerType.Touch && it.pressed } >= 2) {
                            // A second finger: the reader zooms, and this finger's stroke or symbol was no mark.
                            if (erasing) viewModel.eraseEnd() else stroke?.let(ink::cancelStroke)
                            active = null
                            stroke = null
                            stamping = null
                            erasing = false
                            continue
                        }
                        if (change == null || !change.pressed) {
                            // Lifted (or gone): the stroke ends here, whatever other pointers still touch.
                            // Where it lifts: a device's resampled moves can lag behind the finger.
                            if (change != null) {
                                stamping?.let { (_, symbol) ->
                                    viewModel.place(
                                        index,
                                        stampPoint(change.position),
                                        symbol,
                                    )
                                }
                            }
                            if (erasing) {
                                viewModel.eraseEnd()
                            } else {
                                stroke?.let { s ->
                                    if (change != null) {
                                        ink.finishStroke(
                                            input(change.position, change.uptimeMillis, change),
                                            s,
                                        )
                                    } else {
                                        ink.cancelStroke(s)
                                    }
                                }
                            }
                            change?.consume()
                            active = null
                            stroke = null
                            stamping = null
                            erasing = false
                            continue
                        }
                        stamping?.let { (_, symbol) -> stamping = stampPoint(change.position) to symbol }
                        if (erasing) {
                            (change.historical.map { it.position } + change.position).forEach {
                                viewModel.eraseAt(
                                    index,
                                    pagePoint(it),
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
                                    .forEach { (position, time) -> batch.add(input(position, time, change)) }
                                ink.addToStroke(batch, s)
                            }
                        }
                        change.consume()
                    }
                }
            },
    )
}

/** How far above a finger a symbol is placed: about a centimetre, clear of the fingertip. */
private val FINGER_LIFT = 56.dp
