package nl.imreboersma.volti.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import nl.imreboersma.volti.R
import nl.imreboersma.volti.annotate.MarkChoices
import nl.imreboersma.volti.annotate.PenColor
import nl.imreboersma.volti.annotate.Tool
import nl.imreboersma.volti.annotate.drawStamp
import nl.imreboersma.volti.annotate.stampLabel
import nl.imreboersma.volti.data.Choice
import nl.imreboersma.volti.data.inOrder
import nl.imreboersma.volti.data.moved
import nl.imreboersma.volti.data.shown
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.components.VoltiIcons

/** A symbol in a chip, as a part of its 24 dp: as large as the words beside it. */
private const val SYMBOL_SIZE = 0.8f

/** The handle at the start of a chip, where a drag starts. */
private val HANDLE_WIDTH = 36.dp

/** A change to choices as they are stored now. */
internal typealias ChoiceChange<T> = ((List<Choice<T>>) -> List<Choice<T>>) -> Unit

/**
 * The pen colours and the symbols that the toolbar shows (#120). A tap on a chip shows or hides it. I drag its handle
 * to move it. The last one that shows cannot go.
 */
internal fun LazyListScope.markChoiceItems(
    choices: MarkChoices,
    onColors: ChoiceChange<PenColor>,
    onStamps: ChoiceChange<Tool>,
) {
    item { Heading(stringResource(R.string.pen_colors)) }
    item {
        ChoiceChips(choices.colors, { stringResource(it.label) }, onColors) { pen, _ ->
            // A light ring, so that black shows on a chip that is on (filled with ink) too.
            Box(
                Modifier.size(20.dp).clip(CircleShape).background(Color(pen.argb))
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
            )
        }
    }
    item { Heading(stringResource(R.string.symbols)) }
    item {
        ChoiceChips(choices.stamps, { stringResource(stampLabel(it)) }, onStamps) { stamp, ink ->
            Canvas(Modifier.size(24.dp)) { drawStamp(stamp, center, size.minDimension * SYMBOL_SIZE, ink) }
        }
    }
    item {
        Text(
            stringResource(R.string.mark_choices_detail),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Space.s4, vertical = Space.s2),
        )
    }
}

@Composable
private fun Heading(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleSmall,
    modifier = Modifier.padding(start = Space.s4, top = Space.s4, bottom = Space.s2).semantics { heading() },
)

/**
 * A drag of a chip by its handle. The row of chips gets the touches, so that where my finger is does not move with
 * the chip: [move] gets it in the row.
 */
private class ChipDrag<T> {
    var dragging by mutableStateOf<T?>(null)

    /** The order while I drag, and until the store has the new one: no jump back after I let go. */
    var order by mutableStateOf<List<Choice<T>>?>(null)
    val bounds = mutableStateMapOf<T, Rect>()

    /** Where the chip is drawn, from its place in the row. */
    var shift by mutableStateOf(Offset.Zero)
        private set
    private var grab = Offset.Zero
    private var over: T? = null

    /** The chip whose handle (the first [handle] px, at the right in a right-to-left language) is at [at], if any. */
    fun handleAt(at: Offset, handle: Float, rtl: Boolean) = bounds.entries.firstOrNull { (_, place) ->
        at in place && if (rtl) at.x > place.right - handle else at.x < place.left + handle
    }?.key

    fun start(item: T, choices: List<Choice<T>>, at: Offset) {
        dragging = item
        order = choices
        grab = at - (bounds[item]?.topLeft ?: Offset.Zero)
        over = item
    }

    /** The chip follows my finger. When my finger comes over another chip, the chip takes its place. */
    fun move(item: T, finger: Offset) {
        val place = bounds[item] ?: return
        shift = finger - grab - place.topLeft
        val now = order.orEmpty()
        val under = now.firstOrNull { bounds[it.item]?.contains(finger) == true }?.item
        // Once for each chip that my finger comes to. The places in the row are new only after the next layout.
        if (under != over && under != null && under != item) {
            val to = now.indexOfFirst { it.item == under }
            order = now.toMutableList().apply { add(to, removeAt(indexOfFirst { it.item == item })) }
        }
        over = under
    }

    /** The order that I dropped. */
    fun end(): List<T> {
        dragging = null
        shift = Offset.Zero
        return order.orEmpty().map { it.item }
    }

    fun cancel() {
        dragging = null
        shift = Offset.Zero
        order = null
    }
}

/**
 * The [choices] as chips in my order. While I drag a handle, the chip follows my finger, and the others make room
 * where it is. The new order goes to the store when I let go. TalkBack moves a chip with its actions instead.
 */
@Composable
private fun <T> ChoiceChips(
    choices: List<Choice<T>>,
    name: @Composable (T) -> String,
    onChange: ChoiceChange<T>,
    icon: @Composable (T, ink: Color) -> Unit,
) {
    val drag = remember { ChipDrag<T>() }
    // The gesture stays while the list changes: it reads the list of now.
    val now by rememberUpdatedState(choices)
    val change by rememberUpdatedState(onChange)
    LaunchedEffect(choices) { if (drag.dragging == null) drag.order = null }
    val one = choices.count { it.shown } == 1
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Space.s2),
        verticalArrangement = Arrangement.spacedBy(Space.s2),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.s4)
            .pointerInput(rtl) { dragByHandle(drag, rtl, { now }) { dropped -> change { it.inOrder(dropped) } } },
    ) {
        (drag.order ?: choices).forEachIndexed { i, choice ->
            val item = choice.item
            key(item) {
                val dragged = drag.dragging == item
                ChoiceChip(
                    name(item),
                    choice,
                    stringResource(R.string.tool_position, i + 1, choices.size),
                    canHide = !one,
                    onChange = onChange,
                    first = i == 0,
                    last = i == choices.lastIndex,
                    icon = { ink -> icon(item, ink) },
                    modifier = Modifier
                        .onGloballyPositioned { drag.bounds[item] = it.boundsInParent() }
                        .zIndex(if (dragged) 1f else 0f)
                        .graphicsLayer {
                            val (x, y) = if (dragged) drag.shift else Offset.Zero
                            translationX = x
                            translationY = y
                        },
                )
            }
        }
    }
}

/**
 * A touch that starts on a handle drags its chip. Other touches go on to the chips (a tap) and to the list (a scroll).
 */
private suspend fun <T> PointerInputScope.dragByHandle(
    drag: ChipDrag<T>,
    rtl: Boolean,
    choices: () -> List<Choice<T>>,
    onDrop: (List<T>) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val item = drag.handleAt(down.position, HANDLE_WIDTH.toPx(), rtl) ?: return@awaitEachGesture
    val slop = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
    drag.start(item, choices(), down.position)
    drag.move(item, slop.position)
    val dropped = drag(slop.id) { change ->
        change.consume()
        drag.move(item, change.position)
    }
    if (dropped) onDrop(drag.end()) else drag.cancel()
}

/**
 * One chip: the handle, then the colour or symbol and its name. On: filled, with a check, as [ToggleChip] is. The
 * last one that shows ([canHide] false) does not go off. TalkBack reads its [position] and moves it with the actions
 * of the chip, as the handle is only for a finger.
 */
@Composable
private fun <T> ChoiceChip(
    label: String,
    choice: Choice<T>,
    position: String,
    canHide: Boolean,
    onChange: ChoiceChange<T>,
    first: Boolean,
    last: Boolean,
    icon: @Composable (ink: Color) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val earlier = stringResource(R.string.move_earlier)
    val later = stringResource(R.string.move_later)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .heightIn(min = TouchTarget)
            .clip(shape)
            .background(if (choice.shown) scheme.secondaryContainer else Color.Transparent)
            .border(1.dp, scheme.outline, shape),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(width = HANDLE_WIDTH, height = TouchTarget).clearAndSetSemantics { },
        ) {
            Icon(VoltiIcons.DragHandle, contentDescription = null, tint = scheme.onSurfaceVariant)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s2),
            modifier = Modifier
                .heightIn(min = TouchTarget)
                .toggleable(
                    value = choice.shown,
                    enabled = canHide || !choice.shown,
                    role = Role.Checkbox,
                ) { on -> onChange { it.shown(choice.item, on) } }
                .semantics {
                    stateDescription = position
                    customActions = listOfNotNull(
                        CustomAccessibilityAction(earlier) { onChange { it.moved(choice.item, -1) }.let { true } }
                            .takeIf { !first },
                        CustomAccessibilityAction(later) { onChange { it.moved(choice.item, 1) }.let { true } }
                            .takeIf { !last },
                    )
                }
                .padding(end = Space.s3),
        ) {
            val ink = if (choice.shown) scheme.onSecondaryContainer else scheme.onSurface
            icon(ink)
            Text(label, color = ink)
            if (choice.shown) Icon(VoltiIcons.Check, contentDescription = null, tint = scheme.onSecondaryContainer)
        }
    }
}
