package nl.imreboersma.volti.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.PageArea
import nl.imreboersma.volti.data.PixelSize
import nl.imreboersma.volti.data.TapTurns
import nl.imreboersma.volti.ui.components.ComponentPreviews
import nl.imreboersma.volti.ui.components.PreviewSurface
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.components.iconGlyph
import nl.imreboersma.volti.ui.theme.Ink
import nl.imreboersma.volti.ui.theme.LocalReaderColors
import nl.imreboersma.volti.ui.theme.MaxContentWidth
import nl.imreboersma.volti.ui.theme.Paper
import nl.imreboersma.volti.ui.theme.readerColorsOn
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

/**
 * Where a page is on screen, for what Volti draws over it (annotations). Page [index] shows [area] of it as a
 * [bitmapWidth] x [bitmapHeight] bitmap, fitted in the box and seen in [region]. Only a [Region.Whole] page takes
 * input. With two pages side by side, [slot] is the part of the box where this page is. Null: the whole box.
 */
data class PageOverlay(
    val index: Int,
    val area: PageArea,
    val bitmapWidth: Int,
    val bitmapHeight: Int,
    val region: Region,
    val slot: Rect? = null,
    /** For a line of a page: width over height of the whole page. My marks are cut to the line. */
    val lineShape: Float? = null,
    /** While I correct the lines, my marks show and the pen does not write. */
    val onlyToSee: Boolean = false,
)

/**
 * The reader. It draws [overlay] over the pages and [controls] over the reader, for what the reader itself does not
 * know about (annotations). The reader only says where the page is. [onEdge] gets a turn past the last page (+1) or
 * before the first page (-1), for a score that has a next score (a setlist). [enlarged] tells if the page shows
 * enlarged (when I annotate). Then the reader draws its image enlarged and renders the visible area sharp. The overlays
 * draw themselves to match. It is a function that the reader reads when it draws, so a pinch does not compose the
 * reader again for every frame. [splits] gives, for each page and the page above it, where the line of that half turn
 * falls, down the page. [onSplit] gets where I dragged one, or is null if I cannot drag. While I am [typing] a text on
 * the page, the keys go to the text, not to the turns.
 */
@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    overlay: @Composable (List<PageOverlay>) -> Unit = {},
    controls: @Composable BoxScope.() -> Unit = {},
    onEdge: ((Int) -> Unit)? = null,
    enlarged: () -> Enlarged = { Enlarged.NONE },
    splits: Map<Pair<Int, Int>, Float> = emptyMap(),
    onSplit: ((page: Int, top: Int, y: Float) -> Unit)? = null,
    typing: Boolean = false,
    onBorders: (page: Int, borders: List<Float>?) -> Unit = { _, _ -> },
    viewModel: ReaderViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // A turn past the last page of the score, or before its first page. [onEdge] then goes to the next or the previous
    // score.
    val edge by rememberUpdatedState(onEdge)
    LaunchedEffect(viewModel) { viewModel.edge.collect { edge?.invoke(it) } }
    val paper by viewModel.paper.collectAsStateWithLifecycle()
    // When Volti knows the paper colour of the score, the reader uses it around the page. Until then, it uses the
    // colour of the theme.
    val colors = paper?.let { readerColorsOn(Color(it)) } ?: LocalReaderColors.current
    // White on black: the pages turn around in their own layer, so around them it is black, with cream on it.
    val inverted by viewModel.inverted.collectAsStateWithLifecycle()
    val taps by viewModel.tapTurns.collectAsStateWithLifecycle()
    val timeAndBattery by viewModel.timeAndBattery.collectAsStateWithLifecycle()
    val around = if (inverted) readerColorsOn(Ink) else colors
    // The reader holds the keyboard focus, for the pedal. Also again after I typed a text, which took it.
    val focus = remember { FocusRequester() }
    LaunchedEffect(typing) { if (!typing) focus.requestFocus() }
    val nextPage = stringResource(R.string.next_page)
    val previousPage = stringResource(R.string.previous_page)
    CompositionLocalProvider(LocalReaderColors provides around) {
        Box(
            modifier = modifier
                .fillMaxSize()
                // Around the page, the paper colour of the score. Until Volti knows it, the surround of the theme.
                .background(LocalReaderColors.current.surround)
                .rendersAtItsSize(viewModel)
                .tapToTurn(viewModel, taps, WindowInsets.systemGestures)
                // Before any focused control. Space on a pedal turns the page. It does not press a toolbar button.
                .onPreviewKeyEvent { !typing && pageTurnKey(it, viewModel) }
                // On the node that TalkBack focuses (the focusable one). TalkBack cannot reach the tap halves.
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(nextPage) {
                            viewModel.next()
                            true
                        },
                        CustomAccessibilityAction(previousPage) {
                            viewModel.previous()
                            true
                        },
                    )
                }
                .focusRequester(focus)
                .focusable(),
            contentAlignment = Alignment.Center,
        ) {
            // The pages and my marks, in the colours of the paper. White on black turns them around as one. Until
            // Volti knows the paper, it is white paper in that layer, also in the dark theme: else a message on it
            // would turn into ink on ink.
            val light = paperLight(paper)
            val effect = if (inverted) rememberInverted(light) else null
            CompositionLocalProvider(
                LocalReaderColors provides if (inverted && paper == null) readerColorsOn(Paper) else colors,
                LocalInvert provides light.takeIf { inverted },
            ) {
                Box(
                    modifier = Modifier.fillMaxSize().then(
                        if (effect != null) Modifier.graphicsLayer { renderEffect = effect } else Modifier,
                    ),
                    contentAlignment = Alignment.Center,
                ) { Pages(state, viewModel, overlay, enlarged, splits, onSplit, onBorders) }
            }
            if (timeAndBattery) TimeAndBattery(Modifier.align(Alignment.TopCenter))
            controls()
            // While I correct the lines, Back is Done.
            val back = { if (state is ReaderState.Correcting) viewModel.correctingLines = false else onBack() }
            BackButton(back, Modifier.align(Alignment.TopStart))
        }
    }
}

@Composable
private fun Pages(
    state: ReaderState,
    viewModel: ReaderViewModel,
    overlay: @Composable (List<PageOverlay>) -> Unit,
    enlarged: () -> Enlarged,
    splits: Map<Pair<Int, Int>, Float>,
    onSplit: ((page: Int, top: Int, y: Float) -> Unit)?,
    onBorders: (page: Int, borders: List<Float>?) -> Unit,
) {
    when (val s = state) {
        ReaderState.Loading -> Opening()

        is ReaderState.Failed -> Text(
            text = readerProblemText(LocalResources.current, s.problem),
            color = LocalReaderColors.current.message,
            modifier = Modifier.widthIn(max = MaxContentWidth).padding(horizontal = Space.s6),
        )

        is ReaderState.Lines -> LinesView(s, viewModel, overlay, enlarged)

        is ReaderState.Correcting -> {
            val done = { viewModel.correctingLines = false }
            LineCorrection(s, overlay, { onBorders(s.page, it) }, done)
        }

        is ReaderState.Page -> if (s.pairs) {
            TwoPagesView(s, viewModel, overlay, enlarged)
        } else {
            PageView(
                s,
                viewModel,
                overlay,
                enlarged,
                splits[s.index to s.topIndex],
                onSplit,
            )
        }
    }
}

/** A window at least this high shows two pages side by side when it is wider than high: Android's medium height. */
private val TWO_PAGES_MIN_HEIGHT = 480.dp

/**
 * The pages render at the size of the reader, again when it changes (a rotation). Two pages side by side when the
 * reader is wider than high and high enough to read two: a tablet on its side, not a phone.
 */
@Composable
private fun Modifier.rendersAtItsSize(viewModel: ReaderViewModel): Modifier {
    val minHeight = with(LocalDensity.current) { TWO_PAGES_MIN_HEIGHT.roundToPx() }
    val linesTop = linesTop()
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun render(it: IntSize) = viewModel.render(
        PixelSize(it.width, it.height),
        wide = it.width > it.height && it.height >= minHeight,
        linesTop = linesTop,
    )
    // The system bars can come and go with the size as it is.
    LaunchedEffect(linesTop) { render(size) }
    return onSizeChanged {
        size = it
        // In this frame: the first page does not wait for the next one.
        render(it)
    }
}

/** Where the lines of the system-by-system view start: under the corner buttons, so that they cover no clef. */
@Composable
internal fun linesTop() = with(LocalDensity.current) { CORNER.roundToPx() } +
    WindowInsets.safeContent.getTop(LocalDensity.current)

/**
 * The lines on screen, from the top, each as Volti rendered it: as wide as the screen, or smaller when it is a whole
 * page. When I zoom in to annotate, they enlarge as one sheet, and [overlay] gets each, in its place on it.
 */
@Composable
private fun LinesView(
    state: ReaderState.Lines,
    viewModel: ReaderViewModel,
    overlay: @Composable (List<PageOverlay>) -> Unit,
    enlarged: () -> Enlarged,
) {
    val res = LocalResources.current
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        // Where each line is, in whole pixels, so that the lines and their marks are in the same place.
        var y = linesTop()
        val placed = state.strips.map { strip ->
            val across = strip.bitmap?.width ?: width
            val high = strip.bitmap?.height ?: with(density) { TouchTarget.roundToPx() }
            val x = (width - across) / 2
            strip to Rect(x.toFloat(), y.toFloat(), (x + across).toFloat(), (y + high).toFloat()).also { y += high }
        }
        val lines = placed.mapNotNull { (strip, slot) ->
            val bitmap = strip.bitmap ?: return@mapNotNull null
            PageOverlay(
                strip.at.page,
                strip.area,
                bitmap.width,
                bitmap.height,
                Region.Whole,
                slot,
                strip.pageShape,
            )
        }
        val sharp = sharpWhenAtRest(lines, width.toFloat(), height.toFloat(), enlarged, viewModel)
        val shown = state.strips.mapNotNull { it.bitmap } + sharp.map { it.bitmap }
        Box(modifier = Modifier.fillMaxSize().tellsWhatShows(viewModel, shown)) {
            Box(modifier = Modifier.fillMaxSize().enlargedPage(enlarged)) {
                placed.forEach { (strip, slot) ->
                    val at = Modifier.offset { IntOffset(slot.left.toInt(), slot.top.toInt()) }
                    val bitmap = strip.bitmap
                    if (bitmap == null) {
                        Text(
                            stringResource(R.string.cant_show_page, count(res, strip.at.page + 1)),
                            color = LocalReaderColors.current.message,
                            textAlign = TextAlign.Center,
                            modifier = at.fillMaxWidth(),
                        )
                    } else {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = stringResource(
                                R.string.line_of_page,
                                count(res, strip.at.line + 1),
                                count(res, strip.at.page + 1),
                            ),
                            contentScale = ContentScale.Fit,
                            modifier = at.then(
                                with(density) { Modifier.size(bitmap.width.toDp(), bitmap.height.toDp()) },
                            ),
                        )
                    }
                }
            }
            SharpParts(sharp)
            overlay(lines)
        }
    }
}

/** The corner button next to Annotate that shows this part line by line, or whole pages again. */
@Composable
fun LinesButton(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) = CornerButton(
    stringResource(if (on) R.string.show_whole_pages else R.string.show_lines),
    { onChange(!on) },
    modifier.padding(end = TouchTarget + Space.s2),
    glyph = iconGlyph(if (on) VoltiIcons.WholePage else VoltiIcons.Lines),
)

/**
 * A page-turn pedal is a keyboard. It goes forward on Page Down, right, down and space, and back on Page Up, left and
 * up. One press is one turn, so a pedal that I hold down does not skip pages. The reader still takes its repeats, so
 * they do not move the focus. The reader ignores all other keys, so Esc goes Back (see `MainActivity`).
 */
private fun pageTurnKey(event: KeyEvent, viewModel: ReaderViewModel) = turnKey(event, viewModel::step)

/**
 * True for a key that turns the page (a pedal, a keyboard), and then [turn] gets the direction once for each press:
 * true is forward.
 */
internal fun turnKey(event: KeyEvent, turn: (forward: Boolean) -> Unit): Boolean {
    val forward = when (event.key) {
        Key.PageDown, Key.DirectionRight, Key.DirectionDown, Key.Spacebar -> true
        Key.PageUp, Key.DirectionLeft, Key.DirectionUp -> false
        else -> return false
    }
    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) turn(forward)
    return true
}

/**
 * Back to where I opened the score (an ensemble, my parts, a setlist), for when the back gesture is difficult on a
 * stand. It is faint, because on a cropped score the clef and key signature are in that corner. The corner takes its
 * own taps, so it does not turn the page back.
 */
@Composable
private fun BackButton(onBack: () -> Unit, modifier: Modifier = Modifier) = CornerButton(
    stringResource(R.string.back),
    onBack,
    modifier,
    glyph = iconGlyph(VoltiIcons.ReaderBack),
)

/** A score that is slow to open says so after 400 ms. A score that opens at once shows nothing in between. */
@Composable
internal fun Opening() {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(OPENING_SHOWN_AFTER_MS)
        shown = true
    }
    if (shown) Text(stringResource(R.string.opening_part), color = LocalReaderColors.current.message)
}

private const val OPENING_SHOWN_AFTER_MS = 400L

/**
 * A round button in a corner of the reader, over the music. It is always there but [FAINT]. I see where it is and I can
 * still read the notes under it. The button draws [glyph] (a Material Symbol, [iconGlyph]) in the ink of the reader, or
 * in cream if I can read that better on this paper. The glyph is on a disc of the paper itself, with a ring.
 */
@Composable
fun CornerButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: DrawScope.(ink: Color) -> Unit,
) {
    val colors = LocalReaderColors.current
    Box(
        modifier = modifier
            // Clear of the camera cutout and the gesture edges of the system, also when the bars are hidden on stage.
            .windowInsetsPadding(WindowInsets.safeContent)
            .padding(Space.s3)
            .size(TouchTarget)
            .clip(CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().alpha(FAINT)) {
            drawCircle(colors.surround)
            drawCircle(colors.message, style = Stroke(1.5.dp.toPx()), radius = size.minDimension / 2 - 1.dp.toPx())
            glyph(colors.message)
        }
    }
}

/** How much of a corner button shows. It is enough to find it at a glance, but not enough to hide a clef. */
internal const val FAINT = 0.4f

/**
 * The page on screen. In a half turn, the top of the screen already shows the top of the next page, over this page,
 * with a line between them. Below the line, the end of this page still shows. The line is where I dragged it on this
 * page.
 */
@Composable
private fun PageView(
    page: ReaderState.Page,
    viewModel: ReaderViewModel,
    overlay: @Composable (List<PageOverlay>) -> Unit,
    enlarged: () -> Enlarged,
    splitY: Float?,
    onSplit: ((page: Int, top: Int, y: Float) -> Unit)?,
) {
    val pageModifier = Modifier.enlargedPage(enlarged)
    var box by remember { mutableStateOf(IntSize.Zero) }
    val halfTurnLine = if (page.half) rememberHalfTurnLine(page, box, splitY) else null
    val split = { halfTurnLine?.split ?: MIDDLE }
    // The visible area, rendered sharp when the fingers rest. Not in a half turn, where nothing enlarges.
    val whole = Rect(0f, 0f, box.width.toFloat(), box.height.toFloat())
    val region = if (page.half) Region.Bottom else Region.Whole
    val shown = page.bitmap?.let { PageOverlay(page.index, page.area, it.width, it.height, region) }
    val sharp = sharpWhenAtRest(
        if (page.half || box == IntSize.Zero) emptyList() else listOfNotNull(shown),
        whole.width,
        whole.height,
        enlarged,
        viewModel,
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .showsPages(page, viewModel, page.bitmaps + sharp.map { it.bitmap }),
    ) {
        PageImage(page.bitmap, page.index, region, pageModifier, split)
        SharpParts(sharp)
        shown?.let { overlay(listOf(it)) }
        if (halfTurnLine != null) {
            NextPageTop(page, split, halfTurnLine.placed, enlarged, overlay)
            if (onSplit != null) halfTurnLine.Drag(onSplit)
        }
    }
}

/** Says which pages show, for accessibility services and for tests. Also [tellsWhatShows]. */
@Composable
private fun Modifier.showsPages(page: ReaderState.Page, viewModel: ReaderViewModel, shown: List<Bitmap>): Modifier {
    val shownPage = shownPageText(page)
    return semantics { stateDescription = shownPage }.tellsWhatShows(viewModel, shown)
}

/**
 * Tells the ViewModel what is really on screen ([shown]), so that it never draws into those bitmaps. Compose draws them
 * when it records this frame. The screen shows them after the render thread commits the frame. This runs when the page
 * changes, not every frame. When the reader draws none any more (an error message, or I leave the reader), it says so
 * when that frame is on screen. Then Volti can use the last bitmaps again.
 */
@Composable
private fun Modifier.tellsWhatShows(viewModel: ReaderViewModel, shown: List<Bitmap>): Modifier {
    val view = LocalView.current
    DisposableEffect(view) {
        onDispose {
            viewModel.onDrawn(emptyList())
            view.viewTreeObserver.registerFrameCommitCallback { viewModel.onPresented(emptyList()) }
        }
    }
    return drawWithContent {
        drawContent()
        viewModel.onDrawn(shown)
        view.viewTreeObserver.registerFrameCommitCallback { viewModel.onPresented(shown) }
    }
}

/**
 * Two pages side by side, as a book on the stand: the same height, next to each other in the middle, as high as the
 * screen when they fit. A wider page gets more of the width. The last page of an odd count stays on the left, with
 * nothing beside it. In a half turn, the next page is on the left already, and I still read the right page. When I
 * zoom in to annotate, the two pages enlarge as one sheet, and [overlay] gets both, each in its place on it.
 */
@Composable
private fun TwoPagesView(
    page: ReaderState.Page,
    viewModel: ReaderViewModel,
    overlay: @Composable (List<PageOverlay>) -> Unit,
    enlarged: () -> Enlarged,
) {
    val (leftBitmap, leftIndex) = page.left
    // A page that Volti could not render, or no page, takes the size of the other one.
    val left = leftBitmap ?: page.right
    val right = page.right ?: leftBitmap
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Width over height of each page. A page Volti could not render takes the shape of the other one.
        val leftShape = left?.let { it.width.toFloat() / it.height } ?: A4_PORTRAIT
        val rightShape = right?.let { it.width.toFloat() / it.height } ?: leftShape
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val shownHeight = minOf(height, width / (leftShape + rightShape))
        val x = (width - shownHeight * (leftShape + rightShape)) / 2
        val y = (height - shownHeight) / 2
        val middle = x + shownHeight * leftShape

        // In whole pixels, so that the pages and their marks are in the same place.
        fun slot(left: Float, right: Float) = Rect(
            left.roundToInt().toFloat(),
            y.roundToInt().toFloat(),
            right.roundToInt().toFloat(),
            (y + shownHeight).roundToInt().toFloat(),
        )
        val pages = listOf(
            Triple(leftBitmap, leftIndex, slot(x, middle)),
            Triple(page.right, page.rightIndex, slot(middle, middle + shownHeight * rightShape)),
        )
        val overlays = pages.mapNotNull { (bitmap, index, slot) ->
            if (bitmap == null || index == null) return@mapNotNull null
            PageOverlay(index, page.area, bitmap.width, bitmap.height, Region.Whole, slot)
        }
        val sharp = sharpWhenAtRest(overlays, width, height, enlarged, viewModel)
        Box(modifier = Modifier.fillMaxSize().showsPages(page, viewModel, page.bitmaps + sharp.map { it.bitmap })) {
            Box(modifier = Modifier.fillMaxSize().enlargedPage(enlarged)) {
                for ((bitmap, index, slot) in pages) {
                    if (index == null) continue // Empty beside the last page.
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(slot.left.toInt(), slot.top.toInt()) }
                            .layout { measurable, _ ->
                                val width = slot.width.toInt()
                                val height = slot.height.toInt()
                                val placeable = measurable.measure(Constraints.fixed(width, height))
                                layout(width, height) { placeable.place(0, 0) }
                            },
                    ) { PageImage(bitmap, index, Region.Whole, Modifier) { MIDDLE } }
                }
            }
            SharpParts(sharp)
            overlay(overlays)
        }
    }
}

/**
 * With [pages] enlarged (pages, or lines), the visible area of each, rendered sharp when the fingers rest on a [width]
 * x [height] screen. Empty while they move, or at the whole page.
 */
@Composable
private fun sharpWhenAtRest(
    pages: List<PageOverlay>,
    width: Float,
    height: Float,
    enlarged: () -> Enlarged,
    viewModel: ReaderViewModel,
): List<ReaderViewModel.Sharp> {
    var resting by remember { mutableStateOf<List<Pair<Int, SharpPart>>>(emptyList()) }
    LaunchedEffect(pages, width, height) {
        snapshotFlow { enlarged() }.collectLatest { now ->
            resting = emptyList()
            val parts = pages.mapNotNull { page ->
                val slot = page.slot ?: Rect(0f, 0f, width, height)
                sharpPart(
                    now, page.area, page.bitmapWidth, page.bitmapHeight, slot.width, slot.height, width, height,
                    slot.left, slot.top,
                )?.let { page.index to it }
            }
            if (parts.isNotEmpty()) delay(SHARPEN_AFTER)
            viewModel.sharpen(parts)
            resting = parts
        }
    }
    val sharp by viewModel.sharp.collectAsStateWithLifecycle()
    return sharp.filter { shown -> resting.any { it.first == shown.index && it.second == shown.part } }
}

/**
 * Sharp areas over the enlarged pages, each at its own size, 1:1, where it shows. Volti rendered them at the scale of
 * the screen, so they align with the pages and the marks.
 */
@Composable
private fun SharpParts(sharp: List<ReaderViewModel.Sharp>) {
    if (sharp.isEmpty()) return
    val images = remember(sharp) { sharp.map { it.bitmap.asImageBitmap() to it.part } }
    Canvas(modifier = Modifier.fillMaxSize()) {
        // On whole pixels: between two, the edges of the music would blur again.
        images.forEach { (image, part) ->
            drawImage(image, dstOffset = IntOffset(part.left.roundToInt(), part.top.roundToInt()))
        }
    }
}

/** With two pages, the left page and its index: in a half turn, the next page, unless I still read the left page. */
private val ReaderState.Page.left get() = if (half && rightIndex != topIndex) top to topIndex else bitmap to index

/** The shape of a page in portrait, A4: for a page that Volti could not render, with nothing beside it to go by. */
private const val A4_PORTRAIT = 210f / 297f

/**
 * A tap of a finger on the left half turns back, and on the right half turns forward. With [taps] at the edges, only a
 * tap in the outer [EDGE] at each side turns; with [taps] off, no tap turns. A swipe to the left turns forward,
 * and to the right back. A swipe down or up does not turn. A swipe that starts in the system's [edges] does not turn
 * either: there it shows the system bars or goes Back. The pen writes and never turns, also where no ink can go (a half
 * view).
 */
private fun Modifier.tapToTurn(viewModel: ReaderViewModel, taps: TapTurns, edges: WindowInsets) =
    pointerInput(viewModel, taps) {
        awaitEachGesture {
            val down = awaitFirstDown()
            if (down.type == PointerType.Stylus || down.type == PointerType.Eraser) return@awaitEachGesture
            val up = waitForUpOrCancellation() ?: return@awaitEachGesture
            up.consume()
            val moved = up.position - down.position
            when {
                // A tap that slides a little in a hurry is still a tap.
                moved.getDistance() < SWIPE.toPx() -> tap(up.position.x, size.width.toFloat(), zone(taps), viewModel)

                inEdges(down.position, edges) -> Unit

                abs(moved.x) > abs(moved.y) -> if (moved.x < 0) viewModel.next() else viewModel.previous()
            }
        }
    }

/** The width at each side where a tap turns: half the reader, a strip at the edge, or none. */
private fun PointerInputScope.zone(taps: TapTurns) = when (taps) {
    TapTurns.HALVES -> size.width / 2f
    TapTurns.EDGES -> min(EDGE.toPx(), size.width * EDGE_AT_MOST)
    TapTurns.OFF -> 0f
}

private fun tap(x: Float, width: Float, zone: Float, viewModel: ReaderViewModel) {
    when {
        x < zone -> viewModel.previous()
        x > width - zone -> viewModel.next()
    }
}

/**
 * With taps at the edges, the strip at each side where a tap turns: about 2 cm, as wide as a thumb at the edge of the
 * tablet. Not a share of the width: with two pages side by side, a share would cover the notes. On a narrow phone, a
 * quarter of the width at most.
 */
private val EDGE = 120.dp
private const val EDGE_AT_MOST = 0.25f

private fun PointerInputScope.inEdges(at: Offset, edges: WindowInsets) =
    at.x < edges.getLeft(this, LayoutDirection.Ltr) ||
        at.x > size.width - edges.getRight(this, LayoutDirection.Ltr) ||
        at.y < edges.getTop(this) ||
        at.y > size.height - edges.getBottom(this)

/** A finger that moves further than this swipes. Less is a tap that slid. */
internal val SWIPE = 48.dp

/** Enlarged. At once, the image as it is, stretched (read in the draw phase). At rest, the visible area, sharp. */
private fun Modifier.enlargedPage(enlarged: () -> Enlarged) = graphicsLayer {
    val now = enlarged()
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = now.scale
    scaleY = now.scale
    translationX = now.x
    translationY = now.y
}

/**
 * Which page shows, in words: "Page 3 of 12". In a half turn, also the top of the next page. With two pages, "Pages 3
 * and 4 of 12", and in a half turn "Pages 5 and 4 of 12".
 */
@Composable
private fun shownPageText(page: ReaderState.Page): String {
    val res = LocalResources.current
    val right = page.rightIndex
    return if (page.pairs && right != null) {
        val left = page.left.second
        stringResource(R.string.pages_of, count(res, left + 1), count(res, right + 1), count(res, page.pageCount))
    } else if (page.half) {
        stringResource(
            R.string.page_and_top_of,
            count(res, page.index + 1),
            count(res, page.topIndex + 1),
            count(res, page.pageCount),
        )
    } else {
        stringResource(R.string.page_of, count(res, page.index + 1), count(res, page.pageCount))
    }
}

/**
 * In a half turn, the top of the next page, down to [split] of the screen, over the top of this page. A line shows
 * below it when it is [placed] where Volti keeps it.
 */
@Composable
private fun NextPageTop(
    page: ReaderState.Page,
    split: () -> Float,
    placed: Boolean,
    enlarged: () -> Enlarged,
    overlay: @Composable (List<PageOverlay>) -> Unit,
) {
    val background = LocalReaderColors.current.surround
    val line = LocalReaderColors.current.line
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithContent {
                val y = size.height * split()
                clipRect(bottom = y) {
                    drawRect(background) // Covers the top half of this page, also next to a narrower next page.
                    this@drawWithContent.drawContent()
                }
                if (placed) drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 3f)
            },
    ) {
        PageImage(page.top, page.topIndex, Region.Top, Modifier.enlargedPage(enlarged), split)
        page.top?.let { overlay(listOf(PageOverlay(page.topIndex, page.area, it.width, it.height, Region.Top))) }
    }
}

/** Where on screen a page is seen. In a half turn, each page only shows on its side of the line. */
enum class Region { Whole, Top, Bottom }

/**
 * A rendered page, or a message if Volti could not render it, centred in the [region] where it is seen. In a half turn,
 * the line is at [split] of the height of the screen. Volti renders the bitmap to fit this box, so Fit draws it 1:1.
 * During a rotation, Fit shrinks the old page until the new render arrives, and does not clip it.
 */
@Composable
private fun PageImage(bitmap: Bitmap?, index: Int, region: Region, modifier: Modifier, split: () -> Float) {
    if (bitmap == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(
                        when (region) {
                            Region.Whole -> 1f
                            Region.Top -> split()
                            Region.Bottom -> 1f - split()
                        },
                    )
                    .align(if (region == Region.Bottom) Alignment.BottomCenter else Alignment.TopCenter),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.cant_show_page, count(LocalResources.current, index + 1)),
                    color = LocalReaderColors.current.message,
                )
            }
        }
    } else {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().then(modifier),
        )
    }
}

/**
 * How long the fingers rest before Volti renders the visible area sharp. This prevents a render for every step of a
 * pinch.
 */
private val SHARPEN_AFTER = 150.milliseconds

/** The reader's corner button, on the reader's surround. */
@ComponentPreviews
@Composable
internal fun CornerButtonPreview() = PreviewSurface {
    Box(modifier = Modifier.background(LocalReaderColors.current.surround)) { BackButton(onBack = {}) }
}
