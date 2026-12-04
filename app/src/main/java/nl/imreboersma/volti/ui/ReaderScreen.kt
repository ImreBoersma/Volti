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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.PageArea
import nl.imreboersma.volti.data.PixelSize
import nl.imreboersma.volti.ui.components.ComponentPreviews
import nl.imreboersma.volti.ui.components.PreviewSurface
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.components.iconGlyph
import nl.imreboersma.volti.ui.theme.LocalReaderColors
import nl.imreboersma.volti.ui.theme.MaxContentWidth
import nl.imreboersma.volti.ui.theme.readerColorsOn
import kotlin.time.Duration.Companion.milliseconds

/**
 * Where a page is on screen, for whatever is drawn over it (annotations): page [index], showing [area] of it as a
 * [bitmapWidth] x [bitmapHeight] bitmap fitted in the box, seen in [region]. Only a [Region.Whole] page takes input.
 */
data class PageOverlay(
    val index: Int,
    val area: PageArea,
    val bitmapWidth: Int,
    val bitmapHeight: Int,
    val region: Region,
)

/**
 * The reader. [overlay] is drawn over each page and [controls] over the reader, for what the reader itself doesn't
 * know about (annotations): it only says where the page is. [onEdge] hears of a turn past the last page (+1) or before
 * the first (-1), for a score that has a next one (a setlist). [enlarged]: the page shows enlarged (while annotating);
 * the reader draws its image so and renders the part on screen sharp. The overlays draw themselves to match. A
 * function, read while drawing: a pinch doesn't compose the reader again for every frame. [splits]: per page and the
 * page above it, where the line of that half turn falls, down the page; [onSplit] hears where I dragged one, null if
 * I can't.
 */
@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    overlay: @Composable (PageOverlay) -> Unit = {},
    controls: @Composable BoxScope.() -> Unit = {},
    onEdge: ((Int) -> Unit)? = null,
    enlarged: () -> Enlarged = { Enlarged.NONE },
    splits: Map<Pair<Int, Int>, Float> = emptyMap(),
    onSplit: ((page: Int, top: Int, y: Float) -> Unit)? = null,
    viewModel: ReaderViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // A turn past the score's last page, or before its first: for [onEdge] to go on to the next or previous score.
    val edge by rememberUpdatedState(onEdge)
    LaunchedEffect(viewModel) { viewModel.edge.collect { edge?.invoke(it) } }
    val paper by viewModel.paper.collectAsStateWithLifecycle()
    // Once the score's paper colour is known, the reader takes it around the page; until then, the theme's.
    val colors = paper?.let { readerColorsOn(Color(it)) } ?: LocalReaderColors.current
    // The reader holds the keyboard focus, for the pedal.
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    val nextPage = stringResource(R.string.next_page)
    val previousPage = stringResource(R.string.previous_page)
    CompositionLocalProvider(LocalReaderColors provides colors) {
        Box(
            modifier = modifier
                .fillMaxSize()
                // Around the page: the score's paper colour, or until it's known the theme's surround.
                .background(LocalReaderColors.current.surround)
                .onSizeChanged { viewModel.render(PixelSize(it.width, it.height)) }
                .tapToTurn(viewModel)
                // Before any focused control: Space on a pedal turns the page, it doesn't press a toolbar button.
                .onPreviewKeyEvent { pageTurnKey(it, viewModel) }
                // On the node TalkBack focuses (the focusable one): the tap halves aren't reachable with TalkBack.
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
            when (val s = state) {
                ReaderState.Loading -> Opening()

                is ReaderState.Failed -> Text(
                    text = readerProblemText(LocalResources.current, s.problem),
                    color = LocalReaderColors.current.message,
                    modifier = Modifier.widthIn(max = MaxContentWidth).padding(horizontal = Space.s6),
                )

                is ReaderState.Page -> PageView(
                    s,
                    viewModel,
                    overlay,
                    enlarged,
                    splits[s.index to s.topIndex],
                    onSplit,
                )
            }
            controls()
            BackButton(onBack, Modifier.align(Alignment.TopStart))
        }
    }
}

/**
 * A page-turn pedal is a keyboard: forward on Page Down, right, down and space, back on Page Up, left and up. One
 * press is one turn: a pedal held down doesn't skip pages. Its repeats are still taken, so they don't move the focus.
 * Anything else is left alone: Esc goes Back (see `MainActivity`).
 */
private fun pageTurnKey(event: KeyEvent, viewModel: ReaderViewModel): Boolean {
    val forward = when (event.key) {
        Key.PageDown, Key.DirectionRight, Key.DirectionDown, Key.Spacebar -> true
        Key.PageUp, Key.DirectionLeft, Key.DirectionUp -> false
        else -> return false
    }
    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
        if (forward) viewModel.next() else viewModel.previous()
    }
    return true
}

/**
 * Back to where I opened it from (an ensemble, my parts, a setlist), for when the back gesture is awkward on a stand.
 * Faint: on a cropped score the clef and key signature sit right in that corner. The corner takes its own taps, so
 * it doesn't turn the page back.
 */
@Composable
private fun BackButton(onBack: () -> Unit, modifier: Modifier = Modifier) = CornerButton(
    stringResource(R.string.back),
    onBack,
    modifier,
    glyph = iconGlyph(VoltiIcons.ReaderBack),
)

/** A score that takes a while to open says so, after 400 ms: one that opens at once shows nothing in between. */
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
 * A round button in a corner of the reader, over the music, always there but [FAINT]: I see where it is and still read
 * the notes under it. [glyph] (a Material Symbol, [iconGlyph]) is drawn in the reader's ink (or cream, whichever reads
 * on this paper), on a disc of the paper itself with a ring.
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
            // Clear of the camera cutout and the system's gesture edges, also with the bars hidden on stage.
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

/** How much of a corner button shows: enough to find it at a glance, not enough to hide a clef. */
private const val FAINT = 0.4f

/**
 * The page on screen. In a half turn, the top of the screen already shows the next page's top, over this page, with a
 * line between them; below the line still the end of this page. The line is where I dragged it on this page.
 */
@Composable
private fun PageView(
    page: ReaderState.Page,
    viewModel: ReaderViewModel,
    overlay: @Composable (PageOverlay) -> Unit,
    enlarged: () -> Enlarged,
    splitY: Float?,
    onSplit: ((page: Int, top: Int, y: Float) -> Unit)?,
) {
    val pageModifier = Modifier.enlargedPage(enlarged)
    var box by remember { mutableStateOf(IntSize.Zero) }
    val halfTurnLine = if (page.half) rememberHalfTurnLine(page, box, splitY) else null
    val split = { halfTurnLine?.split ?: MIDDLE }
    // The part rendered sharp, once the fingers rest; null while they move or at the whole page. Composition sees a
    // pinch twice: as it starts, and at rest.
    var resting by remember { mutableStateOf<SharpPart?>(null) }
    LaunchedEffect(page.index, page.bitmap, page.area, page.half, box) {
        snapshotFlow { enlarged() }.collectLatest { now ->
            resting = null
            val bitmap = page.bitmap
            val part = if (bitmap == null || page.half || box == IntSize.Zero) {
                null
            } else {
                sharpPart(now, page.area, bitmap.width, bitmap.height, box.width.toFloat(), box.height.toFloat())
            }
            if (part != null) delay(SHARPEN_AFTER)
            viewModel.sharpen(page.index, part)
            resting = part
        }
    }
    val sharp by viewModel.sharp.collectAsStateWithLifecycle()
    val shownSharp = sharp?.takeIf { it.index == page.index && it.part == resting && resting != null }
    val view = LocalView.current
    val shownPage = shownPageText(page)
    // Once no page is drawn any more (an error message, leaving the reader), say so when that frame is on
    // screen, so the last bitmaps can be reused.
    DisposableEffect(view) {
        onDispose {
            viewModel.onDrawn(emptyList())
            view.viewTreeObserver.registerFrameCommitCallback { viewModel.onPresented(emptyList()) }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            // Which page is showing, for accessibility services, and for tests.
            .semantics {
                stateDescription = shownPage
            }
            // Tells the ViewModel what is really on screen, so it never draws into those bitmaps: drawn when this
            // frame is recorded, presented once the render thread has committed it. Runs when the page changes,
            // not every frame.
            .drawWithContent {
                drawContent()
                val shown = page.bitmaps + listOfNotNull(shownSharp?.bitmap)
                viewModel.onDrawn(shown)
                view.viewTreeObserver.registerFrameCommitCallback { viewModel.onPresented(shown) }
            },
    ) {
        val region = if (page.half) Region.Bottom else Region.Whole
        PageImage(page.bitmap, page.index, region, pageModifier, split)
        shownSharp?.let { shown ->
            val image = remember(shown) { shown.bitmap.asImageBitmap() }
            // At its own size, 1:1: it was rendered at the screen's scale, so it lines up with the page and the marks.
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawImage(image, topLeft = Offset(shown.part.left, shown.part.top))
            }
        }
        page.bitmap?.let { overlay(PageOverlay(page.index, page.area, it.width, it.height, region)) }
        if (halfTurnLine != null) {
            NextPageTop(page, split, halfTurnLine.placed, enlarged, overlay)
            if (onSplit != null) halfTurnLine.Drag(onSplit)
        }
    }
}

/**
 * Left half turns back, right half turns forward: a finger's tap. The pen writes and never turns, also where no ink
 * can go (a half view).
 */
private fun Modifier.tapToTurn(viewModel: ReaderViewModel) = pointerInput(viewModel) {
    awaitEachGesture {
        val down = awaitFirstDown()
        if (down.type == PointerType.Stylus || down.type == PointerType.Eraser) return@awaitEachGesture
        val up = waitForUpOrCancellation() ?: return@awaitEachGesture
        up.consume()
        if (up.position.x < size.width / 2) viewModel.previous() else viewModel.next()
    }
}

/** Enlarged: the image as it is, stretched, at once (read while drawing); the part on screen sharp at rest. */
private fun Modifier.enlargedPage(enlarged: () -> Enlarged) = graphicsLayer {
    val now = enlarged()
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = now.scale
    scaleY = now.scale
    translationX = now.x
    translationY = now.y
}

/** Which page is showing, in words: "Page 3 of 12", or in a half turn the next page's top as well. */
@Composable
private fun shownPageText(page: ReaderState.Page): String {
    val res = LocalResources.current
    return if (page.half) {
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
 * In a half turn: the next page's top, down to [split] of the screen, over this page's, with a line below it once
 * it is [placed] where it is kept.
 */
@Composable
private fun NextPageTop(
    page: ReaderState.Page,
    split: () -> Float,
    placed: Boolean,
    enlarged: () -> Enlarged,
    overlay: @Composable (PageOverlay) -> Unit,
) {
    val background = LocalReaderColors.current.surround
    val line = LocalReaderColors.current.line
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithContent {
                val y = size.height * split()
                clipRect(bottom = y) {
                    drawRect(background) // Covers this page's top half, also beside a narrower next page.
                    this@drawWithContent.drawContent()
                }
                if (placed) drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 3f)
            },
    ) {
        PageImage(page.top, page.topIndex, Region.Top, Modifier.enlargedPage(enlarged), split)
        page.top?.let { overlay(PageOverlay(page.topIndex, page.area, it.width, it.height, Region.Top)) }
    }
}

/** Where on screen a page is seen: in a half turn, each page only shows on its side of the line. */
enum class Region { Whole, Top, Bottom }

/**
 * A rendered page, or a message if it couldn't be rendered, centred in the [region] where it is seen; in a half turn
 * the line is at [split] of the screen's height. The bitmap is rendered to fit this box, so Fit draws it 1:1; during a
 * rotation, Fit shrinks the old page until the new render lands, instead of clipping it.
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

/** How long the fingers rest before the part on screen is rendered sharp: no render for every step of a pinch. */
private val SHARPEN_AFTER = 150.milliseconds

/** The reader's corner button, on the reader's surround. */
@ComponentPreviews
@Composable
internal fun CornerButtonPreview() = PreviewSurface {
    Box(modifier = Modifier.background(LocalReaderColors.current.surround)) { BackButton(onBack = {}) }
}
