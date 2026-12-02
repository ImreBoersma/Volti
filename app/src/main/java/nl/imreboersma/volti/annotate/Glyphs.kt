// The toolbar's glyphs, drawn: every number is a coordinate or an angle in the 24 dp box a glyph is drawn in.
@file:Suppress("MagicNumber")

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

private fun DrawScope.line(ink: Color, from: Offset, to: Offset) = drawLine(
    ink,
    from,
    to,
    2.5.dp.toPx(),
    StrokeCap.Round,
)
private fun DrawScope.at(dx: Float, dy: Float) = Offset(center.x + dx.dp.toPx(), center.y + dy.dp.toPx())

/** A rubber block at an angle, its rubber end marked off. */
internal fun DrawScope.eraserGlyph(ink: Color) = rotate(-40f) {
    drawRoundRect(
        ink,
        at(-10f, -5.5f),
        Size(20.dp.toPx(), 11.dp.toPx()),
        CornerRadius(2.dp.toPx()),
        Outline(2.5.dp.toPx()),
    )
    line(ink, at(-3f, -5.5f), at(-3f, 5.5f))
}

/** A magnifier with a plus. */
internal fun DrawScope.zoomInGlyph(ink: Color) {
    drawCircle(ink, 7.dp.toPx(), at(-3f, -3f), style = Outline(2.5.dp.toPx()))
    line(ink, at(2.5f, 2.5f), at(9f, 9f))
    line(ink, at(-6.5f, -3f), at(0.5f, -3f))
    line(ink, at(-3f, -6.5f), at(-3f, 0.5f))
}

/** A whole page with three staves on it. */
internal fun DrawScope.wholePageGlyph(ink: Color) {
    drawRect(ink, at(-7f, -9f), Size(14.dp.toPx(), 18.dp.toPx()), style = Outline(2.dp.toPx()))
    listOf(-4f, 0f, 4f).forEach { y -> drawLine(ink, at(-4f, y), at(4f, y), 1.5.dp.toPx()) }
}

/** An arrow turning back over the top, to the left. */
internal fun DrawScope.undoGlyph(ink: Color) {
    val r = 8.dp.toPx()
    drawArc(
        ink,
        180f,
        180f,
        false,
        at(-7f, -5f),
        Size(2 * r, 2 * r),
        style = Outline(2.5.dp.toPx(), cap = StrokeCap.Round),
    )
    line(ink, at(-11f, -1f), at(-7f, 3f))
    line(ink, at(-3f, -1f), at(-7f, 3f))
}

/** An arrow to a bar: the toolbar moves to that edge. */
internal fun DrawScope.moveGlyph(ink: Color, down: Boolean) {
    val s = if (down) -1f else 1f
    line(ink, at(-8f, -9f * s), at(8f, -9f * s))
    line(ink, at(0f, 9f * s), at(0f, -4f * s))
    line(ink, at(-5f, 1f * s), at(0f, -4f * s))
    line(ink, at(5f, 1f * s), at(0f, -4f * s))
}

/** A tick. */
internal fun DrawScope.doneGlyph(ink: Color) {
    line(ink, at(-8f, 0f), at(-2.5f, 6f))
    line(ink, at(-2.5f, 6f), at(9f, -7f))
}
