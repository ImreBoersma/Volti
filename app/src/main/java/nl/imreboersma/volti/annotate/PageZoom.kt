package nl.imreboersma.volti.annotate

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput

/** The maximum enlargement of the page when I annotate. A note head is then about the size of the tip of the pen. */
const val MAX_ZOOM = 4f

/**
 * How much the page is enlarged, and where. A point at x on the page shows at x * [scale] + [offset]. At 1, the whole
 * page shows, as the reader shows it. Volti keeps the page over the whole screen, so there is no empty space next to it
 * when it is zoomed in.
 */
@Stable
class PageZoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    val zoomed get() = scale > 1f

    /**
     * Only a whole page zooms. In a half turn, two pages share the screen and neither takes marks. The page on screen
     * sets this. When it is off, the page shows unzoomed.
     */
    var allowed by mutableStateOf(true)
        private set

    fun allow(whole: Boolean) {
        allowed = whole
        if (!whole) reset()
    }

    /**
     * Two fingers moved. The page enlarges by [zoom] around [centroid] (on screen) and moves by [pan], in a box of
     * [width] x [height]. The point under the fingers stays under them.
     */
    fun transform(centroid: Offset, pan: Offset, zoom: Float, width: Float, height: Float) {
        if (!allowed) return
        val next = (scale * zoom).coerceIn(1f, MAX_ZOOM)
        val moved = centroid - (centroid - offset) * (next / scale) + pan
        scale = next
        offset = Offset(moved.x.coerceIn(width - width * next, 0f), moved.y.coerceIn(height - height * next, 0f))
    }

    /** Back to the whole page. */
    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }
}

/**
 * While [enabled] (when I annotate), two fingers enlarge and move the page. This takes the fingers before the page and
 * its marks see them, so they do not draw or turn a page. Not with a pen on the glass, because a hand that rests on the
 * glass must not move the music under it.
 */
fun Modifier.zoomToAnnotate(zoom: PageZoom, enabled: Boolean) = pointerInput(enabled) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        var penDown = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            penDown = penDown || event.changes.any { it.type == PointerType.Stylus || it.type == PointerType.Eraser }
            val fingers = event.changes.filter { it.type == PointerType.Touch && it.pressed && it.previousPressed }
            if (!penDown && fingers.size >= 2) {
                val (centroid, before) = fingers.centroids()
                val spread = fingers.spread(centroid) { it.position }
                val spreadBefore = fingers.spread(before) { it.previousPosition }
                val change = if (spreadBefore > 0f) spread / spreadBefore else 1f
                zoom.transform(centroid, centroid - before, change, size.width.toFloat(), size.height.toFloat())
                event.changes.forEach { if (it.type == PointerType.Touch) it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** Where the fingers' middle is now, and was before this event. */
private fun List<PointerInputChange>.centroids() =
    Offset(sumOf { it.position.x.toDouble() }.toFloat() / size, sumOf { it.position.y.toDouble() }.toFloat() / size) to
        Offset(
            sumOf { it.previousPosition.x.toDouble() }.toFloat() / size,
            sumOf { it.previousPosition.y.toDouble() }.toFloat() / size,
        )

/** How far apart the fingers are: their mean distance from [middle]. */
private fun List<PointerInputChange>.spread(middle: Offset, at: (PointerInputChange) -> Offset) =
    sumOf { (at(it) - middle).getDistance().toDouble() }.toFloat() / size
