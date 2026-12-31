package nl.imreboersma.volti.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.PageArea
import nl.imreboersma.volti.ui.components.ComponentPreviews
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.components.iconGlyph
import nl.imreboersma.volti.ui.theme.VoltiTheme
import kotlin.math.roundToInt

/** A border and the next are at least this far apart, in heights of the page. */
private const val MIN_LINE = 0.02f

/** The corner button in the line view, left of the one for whole pages. */
@Composable
fun CorrectLinesButton(onClick: () -> Unit, modifier: Modifier = Modifier) = CornerButton(
    stringResource(R.string.correct_lines),
    onClick,
    modifier.padding(end = (TouchTarget + Space.s2) * 2),
    glyph = iconGlyph(VoltiIcons.Borders),
)

/**
 * The whole page with the borders between its lines across it. I drag a border to move it, tap the page to add one,
 * and tap the cross at its end to remove it. [overlay] draws my marks on the
 * page. [onChange] gets the borders to keep, or null to find them again.
 */
@Composable
fun LineCorrection(
    state: ReaderState.Correcting,
    overlay: @Composable (List<PageOverlay>) -> Unit,
    onChange: (List<Float>?) -> Unit,
    onDone: () -> Unit,
) {
    // While I drag, the border moves here. Volti keeps it when I let go.
    var borders by remember(state.page, state.borders) { mutableStateOf(state.borders) }
    val change by rememberUpdatedState(onChange)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val shape = state.bitmap?.let { it.width.toFloat() / it.height } ?: (210f / 297f)
        val touch = with(LocalDensity.current) { TouchTarget.toPx() }
        // Under the buttons, also the cross of a border at the top edge: a slip there must not press one.
        val top = linesTop() + touch / 2
        val room = constraints.maxHeight - top
        val height = minOf(room, constraints.maxWidth / shape)
        val width = height * shape
        val x = ((constraints.maxWidth - width) / 2).roundToInt()
        val y = (top + (room - height) / 2).roundToInt()
        val (wide, high) = with(LocalDensity.current) { width.toDp() to height.toDp() }
        Box(
            modifier = Modifier
                .offset { IntOffset(x, y) }
                .size(wide, high)
                .onTap { at ->
                    val new = at.y / height
                    if (borders.none { kotlin.math.abs(it - new) < MIN_LINE }) change((borders + new).sorted())
                },
        ) {
            state.bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
        }
        MarksOnPage(state, Rect(x.toFloat(), y.toFloat(), x + width, y + height), overlay) // Under the borders.
        val res = LocalResources.current
        borders.indices.forEach { i ->
            key(i) {
                Border(
                    count(LocalResources.current, i + 1),
                    Modifier
                        .offset { IntOffset(x, (y + borders[i] * height - touch / 2).roundToInt()) }
                        .size(wide, TouchTarget),
                    onDrag = { delta ->
                        val least = borders.getOrNull(i - 1)?.plus(MIN_LINE) ?: 0f
                        val most = borders.getOrNull(i + 1)?.minus(MIN_LINE) ?: 1f
                        if (least <= most) {
                            borders = borders.toMutableList().also {
                                it[i] = (it[i] + delta / height).coerceIn(
                                    least,
                                    most,
                                )
                            }
                        }
                    },
                    onDragEnd = { change(borders) },
                    // With less than two, the page is one line.
                    onRemove = { change((borders - borders[i]).takeIf { it.size > 1 }.orEmpty()) },
                )
            }
        }
        Row(
            modifier = Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.safeContent).padding(Space.s3),
            horizontalArrangement = Arrangement.spacedBy(Space.s2),
        ) {
            FilledTonalButton(onClick = { onChange(null) }) { Text(stringResource(R.string.find_lines_again)) }
            FilledTonalButton(onClick = onDone) { Text(stringResource(R.string.done)) }
        }
    }
}

/** Border [number], with a cross at its end. I drag it up and down. */
@Composable
private fun Border(
    number: String,
    modifier: Modifier,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onRemove: () -> Unit,
) {
    val name = stringResource(R.string.line_border, number)
    val color = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .draggable(rememberDraggableState(onDrag), Orientation.Vertical, onDragStopped = { onDragEnd() })
            .pointerInput(Unit) { detectTapGestures {} } // A tap on a border turns no page, and adds no border.
            .semantics { contentDescription = name },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx())
        }
        CornerCross(stringResource(R.string.remove_border, number), onRemove, Modifier.align(Alignment.CenterEnd))
    }
}

/**
 * A tap, and only a tap: a swipe still turns the page. It takes the lift of the finger, so that the reader around it
 * does not see the tap.
 */
private fun Modifier.onTap(tap: (Offset) -> Unit) = pointerInput(tap) {
    awaitEachGesture {
        val down = awaitFirstDown()
        val up = waitForUpOrCancellation() ?: return@awaitEachGesture
        if ((up.position - down.position).getDistance() < SWIPE.toPx()) {
            up.consume()
            tap(up.position)
        }
    }
}

@Composable
private fun CornerCross(label: String, onClick: () -> Unit, modifier: Modifier) = Box(
    modifier = modifier
        .size(TouchTarget)
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.size(24.dp)) {
        drawCircle(colors.primary)
        val arm = size.minDimension / 5
        for (way in listOf(1f, -1f)) {
            drawLine(colors.onPrimary, center - Offset(arm, arm * way), center + Offset(arm, arm * way), 2.dp.toPx())
        }
    }
}

/** My marks on the page at [slot], only to see, so that I put a border where it cuts none. */
@Composable
private fun MarksOnPage(state: ReaderState.Correcting, slot: Rect, overlay: @Composable (List<PageOverlay>) -> Unit) {
    val bitmap = state.bitmap ?: return
    val whole = Region.Whole
    overlay(listOf(PageOverlay(state.page, PageArea.WHOLE, bitmap.width, bitmap.height, whole, slot, onlyToSee = true)))
}

@ComponentPreviews
@Composable
private fun LineCorrectionPreview() = VoltiTheme {
    LineCorrection(ReaderState.Correcting(0, 1, null, listOf(0.1f, 0.4f, 0.7f, 0.95f)), {}, {}, {})
}
