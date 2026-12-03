package nl.imreboersma.volti.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.PageArea
import nl.imreboersma.volti.ui.components.TouchTarget
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The line stays this far from the screen's top and bottom: both pages keep a system's worth in view. */
internal const val MIN_SPLIT = 0.15f
internal const val MAX_SPLIT = 0.85f

/** Where the line is without one dragged: the middle. */
internal const val MIDDLE = 0.5f

/** One step of the line moved without dragging (TalkBack), of the screen's height. */
private const val SPLIT_STEP = 0.05f

private const val PERCENT = 100

/**
 * How a page lies in the reader: [area] of it, rendered [bitmapWidth] x [bitmapHeight], fit into [box] and centred, as
 * the reader draws it. So the line of a half turn stays between the same two systems, also after a rotation or a crop.
 */
internal class PageFit(private val area: PageArea, bitmapWidth: Int, bitmapHeight: Int, private val box: IntSize) {
    private val fitted = fitted(bitmapWidth, bitmapHeight, box.width.toFloat(), box.height.toFloat())

    /** [y] down the whole page (0 to 1) as a fraction of the screen's height. */
    fun toScreen(y: Float) = (fitted.top + (y - area.top) / (area.bottom - area.top) * fitted.height) / box.height

    /** A fraction of the screen's height as how far down the whole page it is (0 to 1). */
    fun toPage(screen: Float) =
        (area.top + (screen * box.height - fitted.top) / fitted.height * (area.bottom - area.top)).coerceIn(0f, 1f)

    /** Where the line can be: on the page, not in the space around it, and within [MIN_SPLIT] to [MAX_SPLIT]. */
    val range: ClosedFloatingPointRange<Float> = run {
        val low = max(MIN_SPLIT, toScreen(area.top))
        val high = min(MAX_SPLIT, toScreen(area.bottom))
        if (low <= high) low..high else MIDDLE..MIDDLE
    }
}

/**
 * Where the line of a half turn falls ([y] down the bottom page, null: the middle), and who hears a drag: the bottom
 * page, the one above it, and where.
 */
internal class HalfTurnSplit(val y: Float?, val onSplit: ((page: Int, top: Int, y: Float) -> Unit)?)

/**
 * The line of a half turn from page [index] with page [top] above it, in the reader [height] px high: where it is on
 * screen, also while I drag it.
 */
internal class HalfTurnLine(
    private val index: Int,
    private val top: Int,
    private val fit: PageFit?,
    private val halfTurn: HalfTurnSplit,
    private val height: Int,
) {
    /** While I drag it: where it is now, of the screen's height. */
    private var dragged by mutableStateOf<Float?>(null)

    /** It can be drawn where it is kept: not before the page is, rather than in the middle first. */
    val placed get() = halfTurn.y == null || fit != null

    /** Of the screen's height. */
    val split: Float
        get() = (dragged ?: halfTurn.y?.let { fit?.toScreen(it) } ?: MIDDLE)
            .coerceIn(fit?.range ?: MIN_SPLIT..MAX_SPLIT)

    /** Over the page: the line dragged, kept once I let go. Not before the page is drawn, nor if I can't keep it. */
    @Composable
    fun Drag() {
        val fit = fit ?: return
        val onSplit = halfTurn.onSplit ?: return
        HalfTurnLineDrag(
            split = { split },
            height = height,
            onMove = { dragged = it.coerceIn(fit.range) },
        ) { dragged?.let { onSplit(index, top, fit.toPage(it)) } }
    }
}

/** A dragged line goes when the pages, their size or where the line is kept changes. */
@Composable
internal fun rememberHalfTurnLine(page: ReaderState.Page, box: IntSize, halfTurn: HalfTurnSplit): HalfTurnLine {
    val bitmap = page.bitmap
    return remember(
        page.index, page.topIndex, page.half, page.area, bitmap?.width, bitmap?.height, box, halfTurn.y,
        halfTurn.onSplit,
    ) {
        val fit = bitmap?.takeIf { box != IntSize.Zero }?.let { PageFit(page.area, it.width, it.height, box) }
        HalfTurnLine(page.index, page.topIndex, fit, halfTurn, box.height)
    }
}

/**
 * Over a half turn: the line at [split] (of the screen's [height]) held and dragged up or down, to fall between two
 * systems. Held first, so a tap that slides a little mid-music still turns the page. [onMove] while it moves, [onDone]
 * once I let go.
 */
@Composable
internal fun HalfTurnLineDrag(split: () -> Float, height: Int, onMove: (Float) -> Unit, onDone: () -> Unit) {
    val move by rememberUpdatedState(onMove)
    val done by rememberUpdatedState(onDone)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                val reach = TouchTarget.toPx() / 2
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (abs(down.position.y - split() * size.height) > reach) return@awaitEachGesture
                    awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    // Held: the touch is the line's from here, and letting go doesn't turn the page.
                    do {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        change?.consume()
                        if (change?.pressed == true) move(change.position.y / size.height)
                    } while (change?.pressed == true)
                    done()
                }
            },
    )
    LineForTalkBack(split, height, onMove = { move(it) }, onDone = { done() })
}

/** The drag isn't there for TalkBack: the line is, where it is, with a step up and down. */
@Composable
private fun LineForTalkBack(split: () -> Float, height: Int, onMove: (Float) -> Unit, onDone: () -> Unit) {
    val line = stringResource(R.string.half_turn_line)
    val at = stringResource(R.string.line_at, (split() * PERCENT).roundToInt())
    val up = stringResource(R.string.line_up)
    val down = stringResource(R.string.line_down)
    fun step(delta: Float): Boolean {
        onMove(split() + delta)
        onDone()
        return true
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(TouchTarget)
            .offset { IntOffset(0, (split() * height - TouchTarget.toPx() / 2).roundToInt()) }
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
