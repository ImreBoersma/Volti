package nl.imreboersma.volti.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import nl.imreboersma.volti.R
import nl.imreboersma.volti.annotate.PageGeometry
import nl.imreboersma.volti.annotate.Point
import nl.imreboersma.volti.data.PageArea
import nl.imreboersma.volti.ui.components.TouchTarget
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The line stays this far from the top and bottom of the screen. Thus both pages keep one system in view. */
private const val MIN_SPLIT = 0.15f
private const val MAX_SPLIT = 0.85f
private val ANYWHERE = MIN_SPLIT..MAX_SPLIT

/** The position of the line when I did not drag one: the middle. */
internal const val MIDDLE = 0.5f

/** One step when I move the line without a drag (TalkBack), as a fraction of the screen height. */
private const val SPLIT_STEP = 0.05f

private const val PERCENT = 100

/**
 * How a page lies in the reader, through [PageGeometry]: [area] of it, rendered [bitmapWidth] x [bitmapHeight], in
 * [box]. So the line of a half turn stays between the same two systems as the marks, also after a rotation or a crop.
 */
internal class PageFit(area: PageArea, bitmapWidth: Int, bitmapHeight: Int, private val box: IntSize) {
    private val geometry = PageGeometry(area, bitmapWidth, bitmapHeight, box.width.toFloat(), box.height.toFloat())

    /** [y] down the whole page (0 to 1) as a fraction of the screen's height. */
    fun toScreen(y: Float) = geometry.toScreen(Point(0f, y * geometry.pageHeight)).y / box.height

    /** A fraction of the screen's height as how far down the whole page it is (0 to 1). */
    fun toPage(screen: Float) =
        (geometry.toPage(Point(0f, screen * box.height)).y / geometry.pageHeight).coerceIn(0f, 1f)

    /**
     * Where the line can be: on the page (centred, so around the middle), and within [ANYWHERE]. Only the middle when
     * that is nowhere, for example a box with no height for a moment while a window resizes.
     */
    val range = run {
        val low = max(MIN_SPLIT, toScreen(area.top))
        val high = min(MAX_SPLIT, toScreen(area.bottom))
        if (low <= high) low..high else MIDDLE..MIDDLE
    }
}

/**
 * The line of a half turn from page [index] with page [top] above it, kept at [y] down [index] (null: the middle).
 * Its position on screen, also while I drag it. [fit] is null until the page is drawn.
 */
internal class HalfTurnLine(
    private val index: Int,
    private val top: Int,
    private val fit: PageFit?,
    private val y: Float?,
) {
    /** While I drag it: its position now, as a fraction of the screen height. */
    private var dragged by mutableStateOf<Float?>(null)

    /** Volti can draw it at its kept position. Not before the page is drawn, and not in the middle first. */
    val placed get() = y == null || fit != null

    /** Its kept position, as a fraction of the screen height. */
    private val kept = run {
        val there = y?.let { fit?.toScreen(it) }?.takeIf { it.isFinite() } // Not in a box with no height.
        (there ?: MIDDLE).coerceIn(fit?.range ?: ANYWHERE)
    }

    /** Its position now, as a fraction of the screen height. Read in the draw phase, so a drag only draws again. */
    val split get() = dragged ?: kept

    /** Over the page: I drag the line, and [onSplit] when I release it. Not before the page is drawn. */
    @Composable
    fun Drag(onSplit: (page: Int, top: Int, y: Float) -> Unit) {
        val fit = fit ?: return
        HalfTurnLineDrag(
            split = { split },
            kept = kept,
            onMove = { dragged = it.coerceIn(fit.range) },
        ) { dragged?.let { onSplit(index, top, fit.toPage(it)) } }
    }
}

/** A dragged line goes when the pages, their size or the kept position of the line change. */
@Composable
internal fun rememberHalfTurnLine(page: ReaderState.Page, box: IntSize, y: Float?): HalfTurnLine {
    val bitmap = page.bitmap
    val fit = remember(page.area, bitmap?.width, bitmap?.height, box) {
        bitmap?.takeIf { box != IntSize.Zero }?.let { PageFit(page.area, it.width, it.height, box) }
    }
    return remember(page.index, page.topIndex, fit, y) { HalfTurnLine(page.index, page.topIndex, fit, y) }
}

/**
 * Over a half turn: I hold the line at [split] (of the screen height) and drag it up or down, between two
 * systems. Hold first, so a tap that slides a little mid-music still turns the page. [onMove] while it moves, [onDone]
 * when I release it. [kept]: its kept position, for TalkBack.
 */
@Composable
private fun HalfTurnLineDrag(split: () -> Float, kept: Float, onMove: (Float) -> Unit, onDone: () -> Unit) {
    val at by rememberUpdatedState(split)
    val move by rememberUpdatedState(onMove)
    val done by rememberUpdatedState(onDone)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                val reach = TouchTarget.toPx() / 2
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (abs(down.position.y - at() * size.height) > reach) return@awaitEachGesture
                    awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    // Held. From here the touch belongs to the line, and the release does not turn the page.
                    do {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        change?.consume()
                        if (change?.pressed == true) move(change.position.y / size.height)
                    } while (change?.pressed == true)
                    done()
                }
            },
    ) {
        LineForTalkBack(split, kept, onMove, onDone)
    }
}

/**
 * TalkBack cannot use the drag. The line is there, at its [kept] position, with a step up and down. Placed in layout,
 * at [split] of the screen.
 */
@Composable
private fun LineForTalkBack(split: () -> Float, kept: Float, onMove: (Float) -> Unit, onDone: () -> Unit) {
    val line = stringResource(R.string.half_turn_line)
    val at = stringResource(R.string.line_at, (kept * PERCENT).roundToInt())
    val up = stringResource(R.string.line_up)
    val down = stringResource(R.string.line_down)
    fun step(delta: Float): Boolean {
        onMove(split() + delta)
        onDone()
        return true
    }
    Box(
        modifier = Modifier
            .layout { measurable, constraints ->
                val height = TouchTarget.roundToPx()
                val band = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                layout(band.width, band.height) {
                    band.place(0, (split() * constraints.maxHeight - height / 2f).roundToInt())
                }
            }
            .fillMaxWidth()
            .semantics {
                contentDescription = line
                stateDescription = at
                customActions = listOf(
                    CustomAccessibilityAction(up) { step(-SPLIT_STEP) },
                    CustomAccessibilityAction(down) { step(SPLIT_STEP) },
                )
            },
    )
}
