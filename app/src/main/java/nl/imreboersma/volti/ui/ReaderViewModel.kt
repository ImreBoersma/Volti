package nl.imreboersma.volti.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.imreboersma.volti.BuildConfig
import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.ReaderTypes
import nl.imreboersma.volti.data.PageArea
import nl.imreboersma.volti.data.PageNotThereException
import nl.imreboersma.volti.data.PasswordProtectedException
import nl.imreboersma.volti.data.PixelSize
import nl.imreboersma.volti.data.ReaderSettings
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.ScoreDocument
import nl.imreboersma.volti.data.TapTurns
import nl.imreboersma.volti.data.blue
import nl.imreboersma.volti.data.green
import nl.imreboersma.volti.data.red
import nl.imreboersma.volti.data.samplePages
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.render.openIsolated
import kotlin.time.Duration.Companion.milliseconds

sealed interface ReaderState {
    data object Loading : ReaderState

    /** Volti could not open the file. This state is final. */
    data class Failed(val problem: Problem = Problem.Unreadable) : ReaderState

    enum class Problem { Unreadable, PasswordProtected, TooSlow }

    /**
     * Page [index] is on screen. [bitmap] is null when Volti could not render that one page. In a [half] turn, the
     * top half of the screen already shows page [topIndex] (the next page, or the target of a jump) and [top]. [top] is
     * null when Volti could not render that page. The bottom half still shows the end of this page. With two pages
     * side by side ([pairs]), page [rightIndex] shows to the right of it, as [right]. At the last page of an odd count,
     * the right side stays empty: the page keeps its place on the left.
     */
    data class Page(
        val bitmap: Bitmap?,
        val index: Int,
        val pageCount: Int,
        val half: Boolean = false,
        val top: Bitmap? = null,
        /** The area of each page that the bitmaps show. This is the margin crop of the score. */
        val area: PageArea = PageArea.WHOLE,
        val topIndex: Int = index + 1,
        val right: Bitmap? = null,
        val rightIndex: Int? = null,
        val pairs: Boolean = false,
    ) : ReaderState {
        /** Everything this state puts on screen. */
        val bitmaps get() = listOfNotNull(bitmap, top, right)
    }
}

/**
 * Volti does not draw into a bitmap until this long after its replacement, about three frames at 60 Hz. This is
 * its replacement in the state and its replacement on screen, as [ReaderViewModel.onPresented] reports it.
 */
internal const val REUSE_DELAY_MS = 50L

/** The sample for the crop can use this share of the time for a first page. The share is a third. */
private const val SAMPLE_SHARE_OF_OPEN = 3

private const val SAVED_PAGE = "readerPage"
private const val SAVED_HALF = "readerHalf"
private const val SAVED_TOP = "readerTop"
private const val SAVED_SPENT = "readerSpentJumps"
private const val SAVED_READING = "readerReading"
private const val SAVED_PAIRS = "readerPairs"

class ReaderViewModel @JvmOverloads constructor(
    app: Application,
    private val handle: SavedStateHandle,
    private val open: (Uri) -> ScoreDocument = { openIsolated(app, it) },
    private val openTimeoutMs: Long = 10_000,
    private val loadSettings: suspend () -> ReaderSettings = { ReaderSettingsStore(app).settings.first() },
) : AndroidViewModel(app) {
    private val route = handle.toRoute<Reader>(ReaderTypes)

    init {
        Syncer.get(app).mine.reading(true) // The downloads of my parts wait while I read, until onCleared.
    }
    private val uri = route.uri.toUri()

    private val _edge = MutableSharedFlow<Int>(extraBufferCapacity = 1)

    /**
     * A turn past the last page (+1) or back before the first page (-1). The score ends there. This is for the caller
     * that has a next or a previous score. The reader itself does not move.
     */
    val edge: SharedFlow<Int> = _edge.asSharedFlow()

    /** The renderer is not thread-safe. Only this one thread uses everything below this line. */
    private val pdfThread = Dispatchers.IO.limitedParallelism(1)
    private var document: ScoreDocument? = null
    private var size: PixelSize? = null
    private var settings: ReaderSettings? = null

    /** The window has room for two pages side by side (wide, and high enough to read two). */
    private var wide = false

    /** Two pages side by side: room for them, and I did not turn it off. A turn then goes on two pages. */
    private val pairs get() = wide && settings?.twoPages == true

    /**
     * The most room one page gets. With two pages, two thirds of the width: a page in landscape beside one in portrait
     * gets that much. More would render pixels that never show.
     */
    private val pageSize get() = size?.let { if (pairs) PixelSize(it.width * 2 / 3, it.height) else it }

    /** Half turns, as I set them. With two pages side by side, the left page turns first, then the right. */
    private val halfTurns get() = settings?.halfPageTurns == true

    /**
     * One crop for the whole score. Thus the music keeps its size and position on each page, and the pages keep one
     * size, so Volti can use their bitmaps again. The crop is the union of a sample of pages, each in its own renderer
     * call. Volti skips a page that crashes the renderer and marks it broken, not the score. Null until detected.
     */
    private var scoreArea: PageArea? = null

    /**
     * I return to where I was (and to the jumps I took) when Android stopped Volti to free memory. A score that I left
     * myself, or a Volti that I swiped away, opens at its start again with all jumps to take. Its saved state is gone.
     */
    private val turns = PageTurns(
        handle.get<Int>(SAVED_PAGE) ?: 0,
        handle.get<Boolean>(SAVED_HALF) ?: false,
        handle.get<Int>(SAVED_TOP),
        handle.get<ArrayList<String>>(SAVED_SPENT)?.toSet().orEmpty(),
        handle.get<Int>(SAVED_READING),
    )

    /** Whether the screen showed two pages, also before Android stopped Volti. */
    private var shownPairs = handle.get<Boolean>(SAVED_PAIRS) ?: false
    private val current get() = turns.current
    private val half get() = turns.half

    /**
     * Rendered pages around [current], at [size]: the previous page, the current page and the target of the next turn
     * (the next page or a jump target, with half-page turns also the page after it), and the start of my last jump.
     */
    private val window = mutableMapOf<Int, Bitmap>()
    private fun windowPages(pageCount: Int) = shownAndBefore() + turns.ahead(pageCount, halfTurns, pairs)

    /** The pages on screen, and the pages a turn back shows. */
    private fun shownAndBefore() = if (pairs) {
        setOf(current - 2, current - 1, current, current + 1)
    } else {
        setOf(current - 1, current)
    }

    /**
     * I returned to this score from the next score in a setlist. Its jumps count as taken, so a turn from its end goes
     * to that next score again, not round this score. Only for the jumps at the time it opened, the first list given.
     */
    private var spendJumps = route.fromEnd && SAVED_PAGE !in handle

    /** True while I set the target of a jump. Every turn (also a pedal turn) passes jumps and stays in this score. */
    @Volatile
    var findingTarget = false

    /** The jumps that I set on this score, in reading order, as loaded. A turn from their page goes to their target. */
    fun setJumps(jumps: List<PageJump>) {
        viewModelScope.launch(pdfThread) {
            turns.jumps = jumps
            if (spendJumps) {
                spendJumps = false
                turns.spendAll()
                val spent = ArrayList(turns.spentJumps)
                viewModelScope.launch(Dispatchers.Main) { handle[SAVED_SPENT] = spent }
            }
            // Their targets are ready before the turn that needs them.
            val doc = document ?: return@launch
            if (size != null && _state.value is ReaderState.Page) fillWindow(doc)
        }
    }

    /** Pages that threw in the render. Volti does not try them again, because a broken page stays broken. */
    private val brokenPages = mutableSetOf<Int>()

    /** The pages of the score. These are fewer than the file says when a page that the file counts is not there. */
    private var pageCount = 0

    /** The bitmaps that Volti published last, and the bitmaps that they replaced, with the time of the replacement. */
    private var onScreen: List<Bitmap> = emptyList()
    private val leftScreen = ArrayDeque<Pair<Bitmap, Long>>()

    /**
     * What the UI really put on screen, from [onDrawn] and [onPresented]. The state alone is not sufficient.
     * A busy main thread or render thread can keep an older page on screen long after Volti published a newer
     * page. The main thread writes it and the PDF thread reads it, so [drawnLock] guards it.
     */
    private val drawnLock = Any()

    /**
     * Recorded frames that can still be on screen, oldest first, each with the bitmaps that it draws (two in a half
     * turn). These are the frame presented last and all frames drawn after it. Frames reach the screen in that order.
     */
    private val drawn = ArrayDeque<List<Bitmap>>()
    private val stoppedDrawing = ArrayDeque<Pair<Bitmap, Long>>()

    /** Main thread only. */
    private var lastSize: PixelSize? = null
    private var lastWide = false
    private var resizeJob: Job? = null

    private val _state = MutableStateFlow<ReaderState>(ReaderState.Loading)
    val state: StateFlow<ReaderState> = _state

    /** The colour of the paper of the score (ARGB), around the page. Null until Volti examined the score. */
    private val _paper = MutableStateFlow<Int?>(null)
    val paper: StateFlow<Int?> = _paper

    /** The score in cream on black. Read at once, so that the reader is black from its first frames on. */
    private val _inverted = MutableStateFlow(false)
    val inverted: StateFlow<Boolean> = _inverted

    private val _tapTurns = MutableStateFlow(TapTurns.HALVES)

    /** Where a tap turns the page (#121). */
    val tapTurns: StateFlow<TapTurns> = _tapTurns

    private val _timeAndBattery = MutableStateFlow(false)

    /** The time and the battery at the top (#107). */
    val timeAndBattery: StateFlow<Boolean> = _timeAndBattery

    init {
        viewModelScope.launch {
            val settings = loadSettings()
            _inverted.value = settings.inverted
            _tapTurns.value = settings.tapTurns
            _timeAndBattery.value = settings.timeAndBattery
        }
    }

    /**
     * Renders the current page and its neighbours at [size], each page fitted in it. Called again on rotation. The file
     * stays open. In a [wide] window, two pages show side by side. Skips empty and unchanged sizes. After the file
     * failed, it stops permanently.
     */
    fun render(size: PixelSize, wide: Boolean = false) {
        val empty = size.width <= 0 || size.height <= 0
        val unchanged = size == lastSize && wide == lastWide
        if (empty || unchanged || _state.value is ReaderState.Failed) return
        if (lastSize == null) watchFirstPage()
        val resized = size != lastSize
        lastSize = size
        lastWide = wide
        resizeJob?.cancel()
        sharpJob?.cancel()
        resizeJob = onPdfThread { renderAt(size, wide, resized) }
    }

    /** On the PDF thread: [render], once the file is open. */
    private suspend fun renderAt(size: PixelSize, wide: Boolean, resized: Boolean) {
        this.wide = wide
        if (settings == null) settings = loadSettings() // Before the start page: with two pages, it is a pair.
        val doc = document ?: openDocument() ?: return
        // The tablet turned (also while Android stopped Volti). A half view on one page is not a half view on two.
        val turned = pairs != shownPairs
        if (turned) turns.whole()
        if (scoreArea == null) scanScore(doc)
        this.size = size
        if (resized || turned) window.clear() // Each page renders at a new size.
        showCurrent(doc, since = SystemClock.uptimeMillis())
    }

    /** Opens the file, at its start page. Null when it can't: then the reader says so, and that is final. */
    @Suppress("TooGenericExceptionCaught") // Untrusted PDFs. Whatever the renderer throws, Volti cannot show the file.
    private fun openDocument(): ScoreDocument? = try {
        open(uri).also {
            Log.i("Volti", "Opened $uri, ${it.pageCount} pages")
            document = it
            pageCount = it.pageCount
            startAt(pageCount)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Untrusted input. Whatever the parser throws, Volti cannot show this file.
        Diagnostics.w("Can't open $uri", e)
        val problem = if (e is PasswordProtectedException) {
            ReaderState.Problem.PasswordProtected
        } else {
            ReaderState.Problem.Unreadable
        }
        _state.value = ReaderState.Failed(problem)
        null
    }

    /**
     * Examines a sample of pages one time, for the crop ([scoreArea], only with crop margins on) and the paper colour
     * ([paper], always). It uses the median of the sampled pages, so one unusual page does not decide it.
     */
    @Suppress("TooGenericExceptionCaught") // Untrusted PDFs. Whatever the renderer throws, Volti omits that page.
    private fun scanScore(doc: ScoreDocument) {
        val started = SystemClock.uptimeMillis()
        // The crop needs the whole sample. For the paper colour alone, the first page is enough (about 55 ms, not 330).
        val sample = if (settings?.cropMargins == true) samplePages(pageCount) else listOf(0)
        val scans = sample.mapNotNull { index ->
            // Pages that are slow to examine. The crop uses the pages examined until now, in time for the first page.
            if (SystemClock.uptimeMillis() - started > openTimeoutMs / SAMPLE_SHARE_OF_OPEN) return@mapNotNull null
            try {
                doc.scanPage(index)
            } catch (e: PageNotThereException) {
                notThere(doc, index, e)
                null
            } catch (e: Exception) {
                // Not marked broken. A heavy page is possibly only too slow for the short time of one examination.
                Diagnostics.w("Can't look at page ${index + 1} of $uri", e)
                null
            }
        }
        scoreArea = if (settings?.cropMargins == true) {
            scans.map { it.area }.reduceOrNull(
                PageArea::union,
            ) ?: PageArea.WHOLE
        } else {
            PageArea.WHOLE
        }
        _paper.value = scans.map { it.paper }.sortedBy { red(it) + green(it) + blue(it) }
            .getOrNull(scans.size / 2)
        val paper = _paper.value?.let { "#%06X".format(it and 0xffffff) }
        Log.d(
            "Volti",
            "Scanned ${scans.size} pages in ${SystemClock.uptimeMillis() - started} ms: $scoreArea, paper $paper",
        )
    }

    /**
     * Volti cannot interrupt native rendering, and the Play renderer runs every document under one
     * process-wide lock. A file that hangs it would leave a blank reader with the screen kept on.
     * After [openTimeoutMs] without a first page, abandon this file and say so.
     */
    private fun watchFirstPage() {
        viewModelScope.launch {
            delay(openTimeoutMs.milliseconds)
            if (_state.compareAndSet(ReaderState.Loading, ReaderState.Failed(ReaderState.Problem.TooSlow))) {
                Diagnostics.w("Can't open $uri within $openTimeoutMs ms")
            }
        }
    }

    /**
     * The UI calls this when it records a frame that draws [bitmaps]. From now on, they can be on screen. Also for a
     * frame without a page (empty), so a late [onPresented] for it cannot release the pages drawn after it.
     */
    fun onDrawn(bitmaps: List<Bitmap>) = synchronized(drawnLock) {
        if (!sameBitmaps(drawn.lastOrNull(), bitmaps)) drawn.addLast(bitmaps)
    }

    /**
     * The UI calls this after it committed the frame that draws [bitmaps] (empty: no page) to the screen. Then the
     * bitmaps that are only in older frames are off the screen. Bitmaps from newer frames are still on their way.
     * An unknown frame releases nothing. To keep a bitmap too long is safe, but to release it too early is not.
     */
    fun onPresented(bitmaps: List<Bitmap>) = synchronized(drawnLock) {
        val now = SystemClock.uptimeMillis()
        val older = drawn.indexOfFirst { sameBitmaps(it, bitmaps) }.coerceAtLeast(0)
        repeat(older) {
            drawn.removeFirst().filter { gone -> bitmaps.none { it === gone } }.forEach {
                stoppedDrawing.addLast(
                    it to now,
                )
            }
        }
    }

    private fun sameBitmaps(a: List<Bitmap>?, b: List<Bitmap>) =
        a != null && a.size == b.size && a.indices.all { a[it] === b[it] }

    /** An area of page [index], rendered sharp where it shows enlarged ([part]). */
    class Sharp(val index: Int, val part: SharpPart, val bitmap: Bitmap)

    private val _sharp = MutableStateFlow<List<Sharp>>(emptyList())

    /**
     * The visible area of each enlarged page (one, or two side by side), at the resolution of the screen. The music is
     * sharp, not stretched.
     */
    val sharp: StateFlow<List<Sharp>> = _sharp

    private var sharpJob: Job? = null

    /**
     * The bitmaps for the sharp areas, the newest last. Volti draws into one again only when it is off screen (as
     * for pages, [safeToDrawInto]). Volti keeps no more than two for each page on screen. Together, the areas on
     * screen are no larger than the screen.
     */
    private val sharpBitmaps = ArrayDeque<Bitmap>()

    /**
     * Renders each part (of a page, by its index) at the size that it shows. The last request counts, because the
     * fingers moved. No parts: the pages show whole, and the bitmaps go.
     */
    fun sharpen(parts: List<Pair<Int, SharpPart>>) {
        sharpJob?.cancel()
        if (parts.isEmpty()) {
            _sharp.value = emptyList()
            onPdfThread { sharpBitmaps.clear() }
            return
        }
        sharpJob = onPdfThread {
            val doc = document ?: return@onPdfThread
            val taken = _sharp.value.map { it.bitmap }.toMutableList() // On screen, or drawn into for this request.
            val sharp = parts.mapNotNull { (index, part) ->
                renderSharp(doc, index, part, taken)?.let { Sharp(index, part, it) }
            }
            while (sharpBitmaps.size > 2 * parts.size) sharpBitmaps.removeFirst()
            // Cancelled meanwhile (Done, a turn). The render cannot stop, but Volti does not show its result.
            currentCoroutineContext().ensureActive()
            _sharp.value = sharp
        }
    }

    /** One part of [sharpen], into a bitmap that is not [taken]. Null when the page does not render. */
    @Suppress("TooGenericExceptionCaught") // Untrusted PDFs. Whatever the renderer throws, the page stays softer.
    private fun renderSharp(doc: ScoreDocument, index: Int, part: SharpPart, taken: MutableList<Bitmap>) =
        try {
            val reuse = safeToDrawInto(
                sharpBitmaps.filter { b ->
                    taken.none { it === b } && b.width == part.width && b.height == part.height
                },
            )
            doc.renderPage(index, PixelSize(part.width, part.height), reuse, area = part.area).also {
                taken += it
                if (it !== reuse) sharpBitmaps.addLast(it)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The enlarged page still shows, only softer. Volti has nothing to tell.
            Diagnostics.w("Can't render page ${index + 1} of $uri sharp", e)
            null
        }

    fun next() = turn(+1)

    fun previous() = turn(-1)

    /** A turn from a key: [forward] is next, else previous. */
    fun step(forward: Boolean) = if (forward) next() else previous()

    private fun turn(delta: Int) {
        if (findingTarget) return turnPlain(delta)
        if (_state.value !is ReaderState.Page) return
        sharpJob?.cancel() // A turn does not wait for a sharp area of the page that it leaves.
        val tapped = SystemClock.uptimeMillis()
        onPdfThread {
            val doc = document ?: return@onPdfThread
            if (size == null) return@onPdfThread
            // Half a page on: first the top half of the next page over this one, then the next page whole. Back too.
            val moved = if (delta > 0) {
                turns.forward(pageCount, halfTurns, pairs)
            } else {
                turns.back(pageCount, halfTurns, pairs)
            }
            if (moved) showCurrent(doc, since = tapped) else _edge.tryEmit(delta)
        }
    }

    /**
     * A whole page on or back (with two pages, a pair) past all jumps, never to another score. With it, I find the
     * target of a jump I set.
     */
    fun turnPlain(delta: Int) {
        if (_state.value !is ReaderState.Page) return
        sharpJob?.cancel()
        val tapped = SystemClock.uptimeMillis()
        onPdfThread {
            val doc = document ?: return@onPdfThread
            val step = if (pairs) delta * 2 else delta
            if (size != null && turns.plain(step, pageCount)) showCurrent(doc, since = tapped)
        }
    }

    /** The page a newly opened score starts on. */
    private fun startAt(pageCount: Int) {
        val last = (pageCount - 1).coerceAtLeast(0)
        when {
            // I returned from the score after it. Start at its end, where I stopped: with two pages, its last pair.
            route.fromEnd && SAVED_PAGE !in handle -> turns.startAt(if (pairs) last - last % 2 else last)

            // A saved page past the end. The file changed meanwhile.
            current > last -> turns.startAt(last)

            // Half a turn into a page that is not there now. Show the page whole.
            half && turns.top > last -> turns.startAt(current)
        }
    }

    /**
     * Shows [current], from the window if it is there, then fills the surrounding window.
     * Stops before each neighbour when a newer size arrives.
     */
    private suspend fun showCurrent(doc: ScoreDocument, since: Long) {
        val topIndex = turns.top
        val shown = if (half) listOf(current, topIndex) else listOf(current)
        val ready = (shown + listOfNotNull(rightIndex())).all { it in window || it in brokenPages }
        val bitmap = window[current] ?: renderInto(doc, current)
        val top = if (half) window[topIndex] ?: renderInto(doc, topIndex) else null
        val (right, rightIndex) = rightPage(doc)
        // A page that is not there. Show the last page that is there, whole.
        if (pastTheEnd()) {
            findEnd(doc)
            if (pageCount == 0) return run { _state.value = ReaderState.Failed() } // Not even a first page.
            val last = pageCount - 1
            turns.startAt(minOf(current, if (pairs) last - last % 2 else last)) // With two pages, the last pair.
            return showCurrent(doc, since)
        }
        publish(
            ReaderState.Page(
                bitmap, current, pageCount, half, top, scoreArea ?: PageArea.WHOLE, topIndex,
                right = right, rightIndex = rightIndex, pairs = pairs,
            ),
        )
        val page = current
        val isHalf = half
        val reading = turns.reading
        val isPairs = pairs
        shownPairs = isPairs
        val spent = ArrayList(turns.spentJumps)
        // The handle is not thread-safe. Android reads it on the main thread when it stops Volti.
        viewModelScope.launch(Dispatchers.Main) {
            handle[SAVED_PAGE] = page
            handle[SAVED_HALF] = isHalf
            handle[SAVED_TOP] = topIndex
            handle[SAVED_SPENT] = spent
            handle[SAVED_READING] = reading
            handle[SAVED_PAIRS] = isPairs
        }
        // For each page. Only in debug builds, where the time to the turn is measured.
        if (BuildConfig.DEBUG) {
            Log.d(
                "Volti",
                "Page ${current + 1}${if (half) "½" else ""}: ${if (ready) "ready" else "rendered"} " +
                    "${SystemClock.uptimeMillis() - since} ms after the tap",
            )
        }
        fillWindow(doc)
    }

    /**
     * With two pages, the page to the right of [current], and its index. Null at the last page, also when the page
     * after it is not there (the file counts more pages than it has): then this page shows alone.
     */
    private fun rightPage(doc: ScoreDocument): Pair<Bitmap?, Int?> {
        val index = rightIndex() ?: return null to null
        val bitmap = window[index] ?: renderInto(doc, index)
        return if (index < pageCount) bitmap to index else null to null // Rendering it found the end before it.
    }

    /**
     * With two pages, the page to the right of [current], when the score has it. In a half view where I read the left
     * page, the next page.
     */
    private fun rightIndex() = when {
        !pairs -> null
        half && turns.reading == current -> turns.top
        else -> (current + 1).takeIf { it < pageCount }
    }

    /** Whether the last page that the file counts loads. Null until a page did not load. */
    private var lastLoads: Boolean? = null

    /**
     * Page [index] does not load. When the last page that the file counts does not load either, the file counts pages
     * that it does not have, and the score ends before this page. Else this page is a hole: broken, with pages after.
     */
    private fun notThere(doc: ScoreDocument, index: Int, e: Exception) {
        val last = doc.pageCount - 1
        val hole = index < last && (lastLoads ?: loads(doc, last).also { lastLoads = it })
        if (hole) {
            Diagnostics.w("Can't load page ${index + 1} of $uri", e)
            brokenPages += index
        } else {
            Diagnostics.w("Page ${index + 1} of $uri isn't there: the score ends before it", e)
            pageCount = minOf(pageCount, index)
        }
    }

    /** A small examination of page [index]. The page is there, also when broken, but not when it does not load. */
    @Suppress("TooGenericExceptionCaught", "SwallowedException") // A broken page is still there.
    private fun loads(doc: ScoreDocument, index: Int) = try {
        doc.scanPage(index)
        true
    } catch (e: PageNotThereException) {
        false
    } catch (e: Exception) {
        true
    }

    /** On a page, or with a top half, that is not there. */
    private fun pastTheEnd() = current >= pageCount || (half && turns.top >= pageCount)

    /** Whether page [index] is there: rendered (into the window), or broken, but not missing. */
    private fun isThere(doc: ScoreDocument, index: Int): Boolean {
        if (index !in window) renderInto(doc, index)
        return index < pageCount
    }

    /**
     * After a missing page: the last page that is there, as [pageCount]. Few renders, also when the file counts
     * thousands of pages more than it has. It goes back in steps that grow, then halves the gap.
     */
    private fun findEnd(doc: ScoreDocument) {
        var step = 1
        var there = -1 // The last page known to be there.
        while (there < 0 && _state.value !is ReaderState.Failed) {
            val index = (pageCount - step).coerceAtLeast(0)
            when {
                isThere(doc, index) -> there = index
                index == 0 -> return // Not even the first page.
            }
            step *= 2
        }
        while (there + 1 < pageCount && _state.value !is ReaderState.Failed) {
            val middle = (there + pageCount) / 2
            if (isThere(doc, middle)) there = middle
        }
    }

    /** Renders what a turn from here can show next. Forward first, because I usually read forward. */
    private suspend fun fillWindow(doc: ScoreDocument) {
        val before = pageCount
        for (i in turns.ahead(pageCount, halfTurns, pairs) + shownAndBefore()) {
            currentCoroutineContext().ensureActive()
            if (i in 0 until pageCount && i !in window) renderInto(doc, i)
        }
        // A page ahead is not there. The count on screen is the number of pages that are there.
        if (pageCount != before) _state.update { (it as? ReaderState.Page)?.copy(pageCount = pageCount) ?: it }
    }

    private fun publish(page: ReaderState.Page) {
        val now = SystemClock.uptimeMillis()
        onScreen.filter { old -> page.bitmaps.none { it === old } }.forEach { leftScreen.addLast(it to now) }
        onScreen = page.bitmaps
        // Not over a Failed. The time limit possibly abandoned this file while the render ran.
        _state.update { it as? ReaderState.Failed ?: page }
    }

    /**
     * Renders [index], into the bitmap of a page that left the window when that bitmap is safe to
     * draw into. Returns null for a page that throws. The rest of the score stays readable.
     */
    @Suppress("TooGenericExceptionCaught") // Untrusted PDFs. Whatever the renderer throws, Volti omits that page.
    private fun renderInto(doc: ScoreDocument, index: Int): Bitmap? {
        val size = pageSize
        if (index in brokenPages || size == null) return null
        val keep = windowPages(pageCount)
        val dropped = window.keys.filter { it !in keep }.mapNotNull { window.remove(it) }
        val reuse = if (dropped.isEmpty()) null else safeToDrawInto(dropped)
        return try {
            doc.renderPage(index, size, reuse, area = scoreArea ?: PageArea.WHOLE).also { window[index] = it }
        } catch (e: PageNotThereException) {
            notThere(doc, index, e)
            null
        } catch (e: Exception) {
            Diagnostics.w("Can't render page ${index + 1} of $uri", e)
            brokenPages += index
            null
        }
    }

    /**
     * The first of [candidates] that is not the published page and not possibly on screen, and was replaced
     * in both at least [REUSE_DELAY_MS] ago. To draw into a different bitmap can show a half-rendered page.
     */
    private fun safeToDrawInto(candidates: List<Bitmap>): Bitmap? {
        val now = SystemClock.uptimeMillis()
        while (leftScreen.isNotEmpty() && now - leftScreen.first().second >= REUSE_DELAY_MS) leftScreen.removeFirst()
        return synchronized(drawnLock) {
            while (stoppedDrawing.isNotEmpty() &&
                now - stoppedDrawing.first().second >= REUSE_DELAY_MS
            ) {
                stoppedDrawing.removeFirst()
            }
            candidates.firstOrNull { bitmap ->
                onScreen.none { it === bitmap } &&
                    leftScreen.none { it.first === bitmap } &&
                    drawn.none { frame -> frame.any { it === bitmap } } &&
                    stoppedDrawing.none { it.first === bitmap }
            }
        }
    }

    private fun onPdfThread(block: suspend () -> Unit): Job = viewModelScope.launch(pdfThread) {
        if (_state.value !is ReaderState.Failed) block()
    }

    @Suppress("TooGenericExceptionCaught") // The renderer is possibly gone already. Whatever it throws.
    override fun onCleared() {
        Syncer.get(getApplication()).mine.reading(false)
        // viewModelScope is already cancelled. Close on pdfThread, so it waits for a render in flight.
        CoroutineScope(pdfThread).launch {
            try {
                document?.close()
            } catch (e: Exception) {
                Diagnostics.w("Can't close $uri", e)
            }
            document = null
        }
    }
}
