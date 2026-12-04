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

/** The line stays this far from the screen's top and bottom: both pages keep a system's worth in view. */
private const val MIN_SPLIT = 0.15f
private const val MAX_SPLIT = 0.85f
private val ANYWHERE = MIN_SPLIT..MAX_SPLIT

/** Where the line is without one dragged: the middle. */
internal const val MIDDLE = 0.5f

/** One step of the line moved without dragging (TalkBack), of the screen's height. */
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
     * Where the line can be: on the page (centred, so around the middle), and within [ANYWHERE]. The middle only, when
     * that is nowhere: a box with no height for a moment, as a window resizes.
     */
    val range = run {
        val low = max(MIN_SPLIT, toScreen(area.top))
        val high = min(MAX_SPLIT, toScreen(area.bottom))
        if (low <= high) low..high else MIDDLE..MIDDLE
    }
}

/**
 * The line of a half turn from page [index] with page [top] above it, kept at [y] down [index] (null: the middle):
 * where it is on screen, also while I drag it. [fit]: null until the page is drawn.
 */
internal class HalfTurnLine(
    private val index: Int,
    private val top: Int,
    private val fit: PageFit?,
    private val y: Float?,
) {
    /** While I drag it: where it is now, of the screen's height. */
    private var dragged by mutableStateOf<Float?>(null)

    /** It can be drawn where it is kept: not before the page is, rather than in the middle first. */
    val placed get() = y == null || fit != null

    /** Where it is kept, of the screen's height. */
    private val kept = run {
        val there = y?.let { fit?.toScreen(it) }?.takeIf { it.isFinite() } // Not in a box with no height.
        (there ?: MIDDLE).coerceIn(fit?.range ?: ANYWHERE)
    }

    /** Where it is now, of the screen's height: read while drawing, so a drag only draws again. */
    val split get() = dragged ?: kept

    /** Over the page: the line dragged, [onSplit] once I let go. Not before the page is drawn. */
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

/** A dragged line goes when the pages, their size or where the line is kept changes. */
@Composable
internal fun rememberHalfTurnLine(page: ReaderState.Page, box: IntSize, y: Float?): HalfTurnLine {
    val bitmap = page.bitmap
    val fit = remember(page.area, bitmap?.width, bitmap?.height, box) {
        bitmap?.takeIf { box != IntSize.Zero }?.let { PageFit(page.area, it.width, it.height, box) }
    }
    return remember(page.index, page.topIndex, fit, y) { HalfTurnLine(page.index, page.topIndex, fit, y) }
}

/**
 * Over a half turn: the line at [split] (of the screen's height) held and dragged up or down, to fall between two
 * systems. Held first, so a tap that slides a little mid-music still turns the page. [onMove] while it moves, [onDone]
 * once I let go. [kept]: where it is kept, for TalkBack.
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
                    // Held: the touch is the line's from here, and letting go doesn't turn the page.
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
 * The drag isn't there for TalkBack: the line is, where it is [kept], with a step up and down. Placed while laid out,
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
